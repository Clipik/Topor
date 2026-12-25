package app.topor.core.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelListTest {
    private val openRouter = """{"data":[
        {"id":"anthropic/claude-haiku-5.5","name":"Anthropic: Claude Haiku 5.5",
         "architecture":{"input_modalities":["text","image","file"],"output_modalities":["text"]},"pricing":{"prompt":"0.0000001"}},
        {"id":"anthropic/claude-haiku-5.5:batch","name":"Anthropic: Claude Haiku 5.5 (batch)",
         "architecture":{"input_modalities":["text","image"],"output_modalities":["text"]},"pricing":{"prompt":"0.00000005"}},
        {"id":"google/gemini-3.1-flash-image","name":"Google: Nano Banana 2",
         "architecture":{"input_modalities":["image","text"],"output_modalities":["image","text"]},"pricing":{"prompt":"0.0000005"}},
        {"id":"meta/llama-text","name":"Meta: Llama Text",
         "architecture":{"input_modalities":["text"],"output_modalities":["text"]},"pricing":{"prompt":"0"}},
        {"name":"no id"}
    ]}"""

    @Test fun openRouterListKeepsChatModelsWithVisionAndPrice() {
        val list = parseModelList(Provider.OPENROUTER, openRouter)!!
        assertEquals(listOf("anthropic/claude-haiku-5.5", "meta/llama-text"), list.map { it.id })
        val haiku = list[0]
        assertEquals("Anthropic: Claude Haiku 5.5", haiku.label)
        assertEquals(true, haiku.vision)
        assertEquals(0.1, haiku.pricePerMTok!!, 1e-9)
        assertEquals(false, list[1].vision)
        assertEquals(0.0, list[1].pricePerMTok!!, 1e-9)
    }

    @Test fun openAiListDropsVoiceImageAndEmbeddingModels() {
        val body = """{"object":"list","data":[{"id":"gpt-5.6-terra"},{"id":"gpt-5.6-luna"},{"id":"o4-mini"},
            {"id":"text-embedding-3-small"},{"id":"gpt-4o-realtime-preview"},{"id":"gpt-image-1"},{"id":"tts-1"},
            {"id":"whisper-1"},{"id":"gpt-4o-mini-transcribe"},{"id":"gpt-5.3-codex"},{"id":"dall-e-3"}]}"""
        val list = parseModelList(Provider.OPENAI, body)!!
        assertEquals(setOf("gpt-5.6-terra", "gpt-5.6-luna", "o4-mini"), list.map { it.id }.toSet())
        assertNull("OpenAI does not say which models see pictures", list[0].vision)
        assertEquals("gpt-5.6-terra", list.first { it.id == "gpt-5.6-terra" }.label)
    }

    @Test fun geminiIdsLoseTheModelsPrefix() {
        val body = """{"object":"list","data":[{"id":"models/gemini-3.8-flash"},{"id":"models/text-embedding-004"},
            {"id":"models/gemini-3.1-flash-image"},{"id":"models/imagen-4"},{"id":"models/gemini-3.5-flash-lite"}]}"""
        assertEquals(listOf("gemini-3.8-flash", "gemini-3.5-flash-lite"), parseModelList(Provider.GEMINI, body)!!.map { it.id })
    }

    @Test fun customServerKeepsEverything() {
        assertEquals(listOf("my-model"), parseModelList(Provider.CUSTOM, """{"data":[{"id":"my-model"}]}""")!!.map { it.id })
    }

    @Test fun unusableListIsNull() {
        assertNull(parseModelList(Provider.OPENAI, "<html>nope</html>"))
        assertNull(parseModelList(Provider.OPENAI, """{"error":{"message":"bad key"}}"""))
        assertNull(parseModelList(Provider.OPENAI, ""))
    }

    @Test fun recommendedComeFirstOnlyWhenOffered() {
        val live = listOf(
            ModelOption("z-model", "Zeta"),
            ModelOption("anthropic/claude-haiku-5.5", "Anthropic: Claude Haiku 5.5", vision = true, pricePerMTok = 0.1),
            ModelOption("a-model", "Alpha"),
        )
        val shown = modelOptions(Provider.OPENROUTER, live)
        assertEquals(listOf("anthropic/claude-haiku-5.5", "a-model", "z-model"), shown.map { it.id })
        assertTrue(shown[0].recommended)
        assertEquals("дешёвая и быстрая", shown[0].note)
        assertEquals(0.1, shown[0].pricePerMTok!!, 1e-9)
        assertFalse(shown[1].recommended)
    }

    @Test fun withoutLiveListTheRecommendationsAreShown() {
        val shown = modelOptions(Provider.ANTHROPIC, null)
        assertEquals("claude-opus-5-5", shown.first().id)
        assertTrue(shown.all { it.recommended && it.vision == true })
    }

    @Test fun everyServiceButCustomHasADefaultModel() {
        for (p in Provider.entries) {
            assertEquals(p != Provider.CUSTOM, recommendedModels(p).isNotEmpty())
        }
    }

    @Test fun decadansListShowsNoDollarPrices() {
        val list = parseModelList(Provider.DECADANS, """{"data":[{"id":"anthropic/claude-haiku-5.5","pricing":{"prompt":"0.000001"}}]}""")!!
        assertEquals("anthropic/claude-haiku-5.5", list.single().id)
        assertNull(list.single().pricePerMTok)
    }

    @Test fun providerIsRecognizedFromAStoredAddress() {
        assertEquals(Provider.DECADANS, Provider.fromBaseUrl("https://decadans.com/v1"))
        assertEquals(Provider.OPENROUTER, Provider.fromBaseUrl("https://openrouter.ai/api/v1/"))
        assertEquals(Provider.CUSTOM, Provider.fromBaseUrl("http://my-vds:8080/v1"))
        assertEquals(Provider.CUSTOM, Provider.fromBaseUrl(""))
    }
}
