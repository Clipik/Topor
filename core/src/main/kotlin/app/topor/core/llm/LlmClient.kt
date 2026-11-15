package app.topor.core.llm

import app.topor.core.bank.Bank
import app.topor.core.bank.BankSpend
import app.topor.core.domain.Category
import app.topor.core.domain.Receipt
import okhttp3.OkHttpClient
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/**
 * Where and how to ask a model. [baseUrl] is the service root: `https://host/v1` for OpenAI-compatible
 * services, `https://api.anthropic.com` for [Provider.ANTHROPIC].
 */
data class LlmConfig(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val provider: Provider = Provider.CUSTOM,
) {
    companion object {
        /** A built-in service uses its own address; only [Provider.CUSTOM] takes [customUrl]. */
        fun forProvider(provider: Provider, apiKey: String, model: String, customUrl: String = ""): LlmConfig =
            LlmConfig(if (provider == Provider.CUSTOM) customUrl.trim() else provider.baseUrl, apiKey.trim(), model.trim(), provider)
    }
}

sealed interface LlmResult<out T> {
    data class Ok<T>(val value: T) : LlmResult<T>
    data class Fail(val reason: String) : LlmResult<Nothing>
}

fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    // Thinking models reading a receipt photo can take a while; a name takes seconds.
    .readTimeout(120, TimeUnit.SECONDS)
    .writeTimeout(60, TimeUnit.SECONDS)
    .retryOnConnectionFailure(false)
    .build()

/** One way of talking to a service. */
internal interface LlmBackend {
    /** The raw text of the model's reply to [prompt], optionally with a JPEG shown before it. */
    fun ask(prompt: String, jpeg: ByteArray? = null): LlmResult<String>

    fun listModels(): LlmResult<List<ModelOption>>
}

/**
 * Blocking client for what the app asks a model: what a typed expense is, what a receipt photo says,
 * and which models the service offers. Never throws; every failure is an [LlmResult.Fail]. Call off the main thread.
 */
class LlmClient(
    config: LlmConfig,
    http: OkHttpClient = defaultHttp(),
    /** Pauses before the 2nd and 3rd attempt when a service is busy (429 or 5xx). */
    retryDelaysMs: List<Long> = listOf(1_000L, 3_000L),
) {
    private val backend: LlmBackend =
        if (config.provider == Provider.ANTHROPIC) AnthropicBackend(config) else OpenAiCompatBackend(config, http, retryDelaysMs)

    fun classify(text: String, knownItems: List<String>): LlmResult<Classification> =
        when (val r = backend.ask(classifyPrompt(text, knownItems))) {
            is LlmResult.Ok -> parseClassification(r.value)?.let { LlmResult.Ok(it) } ?: LlmResult.Fail("Модель ответила не в том формате")
            is LlmResult.Fail -> r
        }

    fun readReceipt(jpeg: ByteArray): LlmResult<Receipt> =
        when (val r = backend.ask(RECEIPT_PROMPT, jpeg)) {
            is LlmResult.Ok -> parseReceipt(r.value)?.let { LlmResult.Ok(it) } ?: LlmResult.Fail("Не удалось разобрать чек")
            is LlmResult.Fail -> r
        }

    /** Reads a bank message the built-in rules could not: Ok(null) when it is not a spend. */
    fun readBankMessage(bank: Bank, text: String, time: LocalDateTime): LlmResult<BankSpend?> =
        when (val r = backend.ask(bankPrompt(text))) {
            is LlmResult.Ok -> parseBankReply(r.value, bank, time)
            is LlmResult.Fail -> r
        }

    fun listModels(): LlmResult<List<ModelOption>> = backend.listModels()
}

private fun bankPrompt(text: String): String = """
    Это уведомление российского банка: "$text".
    Определи, ушли ли деньги со счёта или карты пользователя (покупка, оплата, списание, перевод другому человеку).
    Поступления, возвраты, отмены, отказы, коды подтверждения и реклама — не списание.

    Ответь только JSON-объектом без пояснений:
    {"spend": true, "amount": 0.0, "currency": "RUB, USD или THB", "merchant": "кому или где заплатили", "transfer": false}
    transfer: true, если это перевод человеку. Если это не списание — {"spend": false}.
""".trimIndent()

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
