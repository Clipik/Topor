package app.topor.core.llm

/** The services the settings screen offers. Every one except [ANTHROPIC] speaks the OpenAI chat API. */
enum class Provider(
    val title: String,
    val note: String,
    val baseUrl: String,
    /** Where the user creates an API key; null for a server of their own. */
    val keyPage: String?,
    /** Whether listing models needs the key (OpenRouter publishes its catalogue openly). */
    val listNeedsKey: Boolean,
) {
    // The app's own service comes first and is what a fresh install offers.
    DECADANS("Декаданс", "GPT, Claude и Gemini одним ключом, оплата в рублях", "https://decadans.com/v1", "https://decadans.com/docs", true),
    OPENROUTER("OpenRouter", "один ключ — модели всех компаний", "https://openrouter.ai/api/v1", "https://openrouter.ai/settings/keys", false),
    ANTHROPIC("Anthropic (Claude)", "Claude напрямую", "https://api.anthropic.com", "https://console.anthropic.com/settings/keys", true),
    OPENAI("OpenAI (GPT)", "GPT напрямую", "https://api.openai.com/v1", "https://platform.openai.com/api-keys", true),
    GEMINI("Google (Gemini)", "Gemini напрямую, есть бесплатный лимит", "https://generativelanguage.googleapis.com/v1beta/openai", "https://aistudio.google.com/apikey", true),
    CUSTOM("Свой адрес", "свой сервер или прокси с OpenAI-совместимым API", "", null, false),
    ;

    companion object {
        /** Recognizes a provider from a stored address (settings saved before providers existed). */
        fun fromBaseUrl(url: String): Provider {
            val u = url.trim().trimEnd('/')
            return entries.firstOrNull { it != CUSTOM && it.baseUrl == u } ?: CUSTOM
        }
    }
}

/** One line in the model list. */
data class ModelOption(
    val id: String,
    val label: String,
    /** True when the model accepts pictures (needed for receipts); null when the service does not say. */
    val vision: Boolean? = null,
    /** US dollars per million input tokens, when the service publishes prices. */
    val pricePerMTok: Double? = null,
    val recommended: Boolean = false,
    val note: String? = null,
)

/** Shown first, and used as-is when the live list cannot be loaded. The first one is the default. */
fun recommendedModels(p: Provider): List<ModelOption> = when (p) {
    Provider.ANTHROPIC -> listOf(
        ModelOption("claude-opus-5-5", "Claude Opus 5.5", vision = true, recommended = true, note = "самая умная"),
        ModelOption("claude-sonnet-5-5", "Claude Sonnet 5.5", vision = true, recommended = true),
        ModelOption("claude-haiku-5-5", "Claude Haiku 5.5", vision = true, recommended = true, note = "дешёвая и быстрая"),
    )
    // The cheap one is the default: naming an expense or reading a receipt does not need more.
    Provider.DECADANS -> listOf(
        ModelOption("anthropic/claude-haiku-5.5", "Claude Haiku 5.5", vision = true, recommended = true, note = "дешёвая и быстрая"),
        ModelOption("anthropic/claude-sonnet-5.6", "Claude Sonnet 5.6", vision = true, recommended = true),
        ModelOption("anthropic/claude-opus-5.6", "Claude Opus 5.6", vision = true, recommended = true, note = "самая умная"),
    )
    Provider.OPENROUTER -> listOf(
        ModelOption("anthropic/claude-opus-5.5", "Claude Opus 5.5", vision = true, recommended = true, note = "самая умная"),
        ModelOption("anthropic/claude-haiku-5.5", "Claude Haiku 5.5", vision = true, recommended = true, note = "дешёвая и быстрая"),
        ModelOption("google/gemini-3.8-flash", "Gemini 3.8 Flash", vision = true, recommended = true),
        ModelOption("openai/gpt-5.6-terra", "GPT-5.6 Terra", vision = true, recommended = true),
    )
    Provider.OPENAI -> listOf(
        ModelOption("gpt-5.6-terra", "GPT-5.6 Terra", vision = true, recommended = true),
        ModelOption("gpt-5.6-luna", "GPT-5.6 Luna", vision = true, recommended = true, note = "дешёвая"),
    )
    Provider.GEMINI -> listOf(
        ModelOption("gemini-3.8-flash", "Gemini 3.8 Flash", vision = true, recommended = true),
        ModelOption("gemini-3.5-flash-lite", "Gemini 3.5 Flash Lite", vision = true, recommended = true, note = "дешёвая"),
    )
    Provider.CUSTOM -> emptyList()
}

private val OPENAI_SKIP = listOf("audio", "realtime", "tts", "transcribe", "image", "search", "embedding", "instruct", "codex", "moderation", "dall-e", "whisper", "davinci", "babbage", "sora")
private val GEMINI_SKIP = listOf("embedding", "image", "tts", "live", "audio", "aqa", "imagen", "veo")

/** Keeps only models that can answer a chat message; the services also list embedders, image and voice models. */
fun isChatModel(p: Provider, id: String): Boolean {
    val i = id.lowercase()
    return when (p) {
        Provider.OPENAI -> (i.startsWith("gpt-") || i.startsWith("chatgpt-") || Regex("^o[0-9]").containsMatchIn(i)) &&
            OPENAI_SKIP.none { it in i }
        Provider.GEMINI -> "gemini" in i && GEMINI_SKIP.none { it in i }
        Provider.OPENROUTER, Provider.DECADANS -> !i.endsWith(":batch")
        Provider.ANTHROPIC, Provider.CUSTOM -> true
    }
}

/**
 * The list the picker shows: recommended models first (only those the service actually offers, when its
 * list is known), then everything else by name. Without a live list, just the recommendations.
 */
fun modelOptions(p: Provider, live: List<ModelOption>?): List<ModelOption> {
    val recommended = recommendedModels(p)
    if (live == null) return recommended
    val byId = live.associateBy { it.id }
    val top = recommended.mapNotNull { r -> byId[r.id]?.let { l -> l.copy(recommended = true, note = r.note, vision = l.vision ?: r.vision) } }
    val topIds = top.map { it.id }.toSet()
    val rest = live.filter { it.id !in topIds }.sortedBy { it.label.lowercase() }
    return top + rest
}
