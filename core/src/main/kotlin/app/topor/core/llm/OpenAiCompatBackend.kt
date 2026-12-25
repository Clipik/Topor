package app.topor.core.llm

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Base64

/** Decadans, OpenRouter, OpenAI, Gemini and self-hosted servers: `POST /chat/completions`, `GET /models`. */
internal class OpenAiCompatBackend(
    private val config: LlmConfig,
    private val http: OkHttpClient,
    private val retryDelaysMs: List<Long>,
) : LlmBackend {

    private fun url(path: String): HttpUrl? = (config.baseUrl.trim().trimEnd('/') + path).toHttpUrlOrNull()

    private fun Request.Builder.auth(): Request.Builder =
        if (config.apiKey.isBlank()) this else header("Authorization", "Bearer ${config.apiKey.trim()}")

    override fun ask(prompt: String, jpeg: ByteArray?): LlmResult<String> {
        val url = url("/chat/completions") ?: return LlmResult.Fail("Неверный адрес API")
        val content: JsonElement = if (jpeg == null) {
            JsonPrimitive(prompt)
        } else {
            buildJsonArray {
                add(buildJsonObject { put("type", "text"); put("text", prompt) })
                add(buildJsonObject {
                    put("type", "image_url")
                    putJsonObject("image_url") { put("url", "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(jpeg)) }
                })
            }
        }
        // No temperature: reasoning models (GPT-5, o-series) reject any value but the default.
        val body = buildJsonObject {
            put("model", config.model)
            // Gemini 3+ always thinks, and its default depth makes simple requests slow enough to time out.
            // Only Gemini gets this: older OpenAI models and some servers reject the field.
            if (config.provider == Provider.GEMINI) put("reasoning_effort", if (jpeg == null) "low" else "medium")
            putJsonArray("messages") { add(buildJsonObject { put("role", "user"); put("content", content) }) }
        }
        return call(
            Request.Builder().url(url).auth()
                .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build(),
        ) { text -> replyText(text)?.let { LlmResult.Ok(it) } ?: LlmResult.Fail("Пустой ответ модели") }
    }

    override fun listModels(): LlmResult<List<ModelOption>> {
        val url = url("/models") ?: return LlmResult.Fail("Неверный адрес API")
        return call(Request.Builder().url(url).auth().get().build()) { text ->
            parseModelList(config.provider, text)?.let { LlmResult.Ok(it) } ?: LlmResult.Fail("Сервис не вернул список моделей")
        }
    }

    /**
     * Sends [request]; a busy service (429, 5xx) gets up to two more tries after [retryDelaysMs].
     * A timeout is not retried: a model that took two minutes would only keep the user waiting.
     */
    private fun <T> call(request: Request, onBody: (String) -> LlmResult<T>): LlmResult<T> {
        var attempt = 0
        while (true) {
            try {
                http.newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    if (response.isSuccessful) return onBody(text)
                    val busy = response.code == 429 || response.code >= 500
                    if (!busy || attempt >= retryDelaysMs.size) {
                        return LlmResult.Fail(
                            "Ошибка API ${response.code}" + (serviceMessage(text)?.let { ": $it" } ?: "") +
                                if (busy) ". Сервис перегружен — попробуйте позже или другую модель" else "",
                        )
                    }
                }
            } catch (e: java.io.InterruptedIOException) {
                return LlmResult.Fail("Сервис не ответил вовремя. Попробуйте ещё раз или выберите модель попроще")
            } catch (e: Exception) {
                return LlmResult.Fail("Нет связи с API: ${e.message ?: e.javaClass.simpleName}")
            }
            Thread.sleep(retryDelaysMs[attempt])
            attempt++
        }
    }

    /** The service's own explanation: `{"error":{"message":…}}`, or Gemini's `[{"error":{…}}]`. */
    private fun serviceMessage(body: String): String? {
        val root = try {
            Json.parseToJsonElement(body)
        } catch (e: Exception) {
            return null
        }
        val obj = (root as? JsonObject) ?: ((root as? JsonArray)?.firstOrNull() as? JsonObject) ?: return null
        val error = obj["error"]
        val message = when (error) {
            is JsonObject -> (error["message"] as? JsonPrimitive)?.content
            is JsonPrimitive -> error.content
            else -> null
        }
        return message?.trim()?.takeIf { it.isNotEmpty() }?.take(200)
    }

    /** `choices[0].message.content`, as a string or as a list of text parts. */
    private fun replyText(responseBody: String): String? {
        val root = try {
            Json.parseToJsonElement(responseBody) as? JsonObject
        } catch (e: Exception) {
            null
        } ?: return null
        val message = ((root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("message") as? JsonObject
        return when (val content = message?.get("content")) {
            is JsonPrimitive -> content.takeIf { it.isString }?.content
            is JsonArray -> content.mapNotNull { ((it as? JsonObject)?.get("text") as? JsonPrimitive)?.content }.joinToString("")
            else -> null
        }?.takeIf { it.isNotBlank() }
    }
}

/**
 * Reads an OpenAI-style `{"data": [{"id": ...}]}` model list, keeping models that can chat.
 * OpenRouter adds names, input/output modalities and prices; Gemini prefixes ids with `models/`.
 */
fun parseModelList(p: Provider, body: String): List<ModelOption>? {
    val root = try {
        Json.parseToJsonElement(body) as? JsonObject
    } catch (e: Exception) {
        null
    } ?: return null
    val data = root["data"] as? JsonArray ?: return null
    return data.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val rawId = (o["id"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val id = rawId.removePrefix("models/")
        if (!isChatModel(p, id)) return@mapNotNull null
        val arch = o["architecture"] as? JsonObject
        val inputs = (arch?.get("input_modalities") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }
        val outputs = (arch?.get("output_modalities") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }
        // Image or voice generators answer with pictures or sound, not text.
        if (outputs != null && (outputs.any { it != "text" })) return@mapNotNull null
        // Decadans charges in its own units, so a dollar price would mislead.
        val price = if (p == Provider.DECADANS) null else ((o["pricing"] as? JsonObject)?.get("prompt") as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it >= 0 }
        ModelOption(
            id = id,
            label = (o["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() } ?: id,
            vision = inputs?.contains("image"),
            pricePerMTok = price?.times(1_000_000),
        )
    }
}
