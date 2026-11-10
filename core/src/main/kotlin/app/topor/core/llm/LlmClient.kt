package app.topor.core.llm

import app.topor.core.domain.Category
import app.topor.core.domain.Receipt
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
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Base64
import java.util.concurrent.TimeUnit

/** Any OpenAI-compatible endpoint. [baseUrl] looks like `https://host/v1`. */
data class LlmConfig(val baseUrl: String, val apiKey: String, val model: String)

sealed interface LlmResult<out T> {
    data class Ok<T>(val value: T) : LlmResult<T>
    data class Fail(val reason: String) : LlmResult<Nothing>
}

fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(60, TimeUnit.SECONDS)
    .writeTimeout(60, TimeUnit.SECONDS)
    .retryOnConnectionFailure(false)
    .build()

/**
 * Blocking client for the two things the app asks a model: what a typed expense is, and what a
 * receipt photo says. Never throws; every failure is an [LlmResult.Fail]. Call off the main thread.
 */
class LlmClient(private val config: LlmConfig, private val http: OkHttpClient = defaultHttp()) {

    fun classify(text: String, knownItems: List<String>): LlmResult<Classification> {
        val content = when (val r = chat(JsonPrimitive(classifyPrompt(text, knownItems)))) {
            is LlmResult.Ok -> r.value
            is LlmResult.Fail -> return r
        }
        return parseClassification(content)?.let { LlmResult.Ok(it) }
            ?: LlmResult.Fail("Модель ответила не в том формате")
    }

    fun readReceipt(jpeg: ByteArray): LlmResult<Receipt> {
        val message = buildJsonArray {
            add(buildJsonObject { put("type", "text"); put("text", RECEIPT_PROMPT) })
            add(buildJsonObject {
                put("type", "image_url")
                putJsonObject("image_url") {
                    put("url", "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(jpeg))
                }
            })
        }
        val content = when (val r = chat(message)) {
            is LlmResult.Ok -> r.value
            is LlmResult.Fail -> return r
        }
        return parseReceipt(content)?.let { LlmResult.Ok(it) }
            ?: LlmResult.Fail("Не удалось разобрать чек")
    }

    private fun chat(userContent: JsonElement): LlmResult<String> {
        val url = (config.baseUrl.trim().trimEnd('/') + "/chat/completions").toHttpUrlOrNull()
            ?: return LlmResult.Fail("Неверный адрес API")
        val body = buildJsonObject {
            put("model", config.model)
            put("temperature", 0)
            putJsonArray("messages") {
                add(buildJsonObject { put("role", "user"); put("content", userContent) })
            }
        }
        return try {
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer ${config.apiKey.trim()}")
                .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) return LlmResult.Fail("Ошибка API ${response.code}")
                replyText(text)?.let { LlmResult.Ok(it) } ?: LlmResult.Fail("Пустой ответ модели")
            }
        } catch (e: Exception) {
            LlmResult.Fail("Нет связи с API: ${e.message ?: e.javaClass.simpleName}")
        }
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

private fun classifyPrompt(text: String, knownItems: List<String>): String {
    val categories = Category.entries.filter { it != Category.NONE }.joinToString(", ") { it.title }
    val known = if (knownItems.isEmpty()) "(пока нет)" else knownItems.take(300).joinToString(", ")
    return """
        Пользователь записал трату одним словом или фразой: "$text".
        Определи, что это за вещь или услуга.

        Категории (выбери ровно одну): $categories.
        Уже известные вещи: $known.

        Правила:
        - item: короткое каноническое название в нижнем регистре, на русском. Если это синоним или
          другое написание одной из известных вещей — верни её название в точности.
        - category: одна из категорий выше, слово в слово.
        - life_months: только для вещей, которыми пользуются дольше полугода (техника, мебель,
          снаряжение, одежда). Оцени, сколько месяцев вещью реально пользуются до замены, а не срок
          гарантии: ноутбук — около 60, телефон — около 36. Для еды, услуг, поездок и расходников — null.

        Ответь только JSON-объектом без пояснений:
        {"item": "...", "category": "...", "life_months": null}
    """.trimIndent()
}

private val RECEIPT_PROMPT = """
    На фото кассовый чек. Прочитай его и верни только JSON-объект без пояснений:
    {"store": "название магазина", "category": "...", "date": "ГГГГ-ММ-ДД или null",
     "currency": "RUB, USD, THB или null", "total": 0.0,
     "items": [{"name": "название позиции", "qty": 1, "price": 0.0}]}

    Правила:
    - category: одна из: ${Category.entries.filter { it != Category.NONE }.joinToString(", ") { it.title }}.
    - total: итоговая сумма к оплате, числом.
    - price: сумма за всю строку (а не за единицу), числом. Скидки и сдачу в позиции не включай.
    - name: как напечатано в чеке, на языке чека.
    - Если на фото не чек или итог не читается — верни {"total": 0}.
""".trimIndent()
