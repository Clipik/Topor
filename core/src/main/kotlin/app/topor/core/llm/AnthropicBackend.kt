package app.topor.core.llm

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.models.beta.messages.BetaBase64ImageSource
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaFallbacksParam
import com.anthropic.models.beta.messages.BetaImageBlockParam
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import java.time.Duration
import java.util.Base64

/** Models that accept `output_config.effort`. */
private val EFFORT_MODELS = Regex("^claude-((fable|mythos|opus|sonnet|haiku)-5|opus-4-[5-9]|sonnet-4-6)")

/** Models that accept server-side refusal fallbacks (`fallbacks: "default"`). */
private val FALLBACK_MODELS = Regex("^claude-(fable-5-[12]|opus-5(-5)?|sonnet-5-5)$")

private const val FALLBACK_BETA = "server-side-fallback-2026-07-01"

/** Claude through Anthropic's own Messages API and Models API, via the official SDK. */
internal class AnthropicBackend(private val config: LlmConfig) : LlmBackend {

    private val client: AnthropicClient by lazy {
        AnthropicOkHttpClient.builder()
            .apiKey(config.apiKey.trim())
            .baseUrl(config.baseUrl.trim().trimEnd('/').ifEmpty { Provider.ANTHROPIC.baseUrl })
            .timeout(Duration.ofSeconds(120))
            .maxRetries(1)
            .build()
    }

    override fun ask(prompt: String, jpeg: ByteArray?): LlmResult<String> = guard {
        val model = config.model.trim()
        val params = MessageCreateParams.builder()
            .model(model)
            // Thinking is on for current models and counts toward this cap; receipts need room for every line.
            .maxTokens(if (jpeg == null) 4_000L else 16_000L)
            .apply {
                if (jpeg == null) {
                    addUserMessage(prompt)
                } else {
                    val image = BetaImageBlockParam.builder()
                        .source(
                            BetaBase64ImageSource.builder()
                                .data(Base64.getEncoder().encodeToString(jpeg))
                                .mediaType(BetaBase64ImageSource.MediaType.IMAGE_JPEG)
                                .build(),
                        )
                        .build()
                    addUserMessageOfContentBlockParams(listOf(BetaContentBlockParam.ofImage(image), BetaContentBlockParam.ofText(prompt)))
                }
                // Naming an expense is a small task: low effort keeps it quick and cheap. Receipts keep the model's default.
                if (jpeg == null && EFFORT_MODELS.containsMatchIn(model)) {
                    outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.LOW).build())
                }
                // If a safety classifier declines, the server retries on a model it picks instead of returning nothing.
                if (FALLBACK_MODELS.matches(model)) {
                    addBeta(FALLBACK_BETA)
                    fallbacks(BetaFallbacksParam.ofDefault())
                }
            }
            .build()
        val response = client.beta().messages().create(params)
        if (response.stopReason().orElse(null) == BetaStopReason.REFUSAL) {
            LlmResult.Fail("Модель отказалась отвечать на этот запрос")
        } else {
            val text = response.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("")
            if (text.isBlank()) LlmResult.Fail("Пустой ответ модели") else LlmResult.Ok(text)
        }
    }

    override fun listModels(): LlmResult<List<ModelOption>> = guard {
        val models = client.models().list().autoPager().map { m ->
            ModelOption(
                id = m.id(),
                label = m.displayName(),
                vision = m.capabilities().map { it.imageInput().supported() }.orElse(null),
            )
        }
        LlmResult.Ok(models)
    }

    private fun <T> guard(block: () -> LlmResult<T>): LlmResult<T> = try {
        block()
    } catch (e: AnthropicServiceException) {
        LlmResult.Fail("Ошибка API ${e.statusCode()}")
    } catch (e: Exception) {
        LlmResult.Fail("Нет связи с API: ${e.message ?: e.javaClass.simpleName}")
    }
}
