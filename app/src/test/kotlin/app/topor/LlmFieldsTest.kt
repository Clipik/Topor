package app.topor

import app.topor.core.llm.Provider
import app.topor.data.LlmFields
import app.topor.data.llmFieldsFrom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LlmFieldsTest {
    @Test fun freshInstallDefaultsToOpenRouterWithItsFirstModel() {
        val f = llmFieldsFrom(providerName = null, url = null, apiKey = "", model = null)
        assertEquals(Provider.OPENROUTER, f.provider)
        assertEquals("anthropic/claude-opus-5.5", f.model)
        assertNull("no key yet", f.config)
    }

    @Test fun settingsSavedAsAnAddressAreRecognized() {
        val known = llmFieldsFrom(null, "https://openrouter.ai/api/v1", "sk-or", "google/gemini-3.8-flash")
        assertEquals(Provider.OPENROUTER, known.provider)
        assertEquals("google/gemini-3.8-flash", known.model)

        val own = llmFieldsFrom(null, "http://vds:8080/v1", "k", "my-model")
        assertEquals(Provider.CUSTOM, own.provider)
        assertEquals("http://vds:8080/v1", own.customUrl)
        assertEquals("http://vds:8080/v1", own.config!!.baseUrl)
    }

    @Test fun unknownStoredProviderFallsBackSafely() {
        assertEquals(Provider.OPENROUTER, llmFieldsFrom("SOMETHING_ELSE", null, "", null).provider)
    }

    @Test fun configNeedsKeyAndModel() {
        assertNull(LlmFields(Provider.ANTHROPIC, "", "", "claude-opus-5-5").config)
        assertNull(LlmFields(Provider.ANTHROPIC, "", "sk-ant", "").config)
        val c = LlmFields(Provider.ANTHROPIC, "", "sk-ant", "claude-opus-5-5").config!!
        assertEquals("https://api.anthropic.com", c.baseUrl)
        assertEquals(Provider.ANTHROPIC, c.provider)
    }

    @Test fun ownServerNeedsAnAddressButMayHaveNoKey() {
        assertNull(LlmFields(Provider.CUSTOM, "", "", "m").config)
        assertNotNull(LlmFields(Provider.CUSTOM, "http://vds/v1", "", "m").config)
    }

    @Test fun modelListCanBeLoadedWhenTheServiceAllowsIt() {
        assertNotNull("OpenRouter lists models without a key", LlmFields(Provider.OPENROUTER, "", "", "").listConfig)
        assertNull(LlmFields(Provider.OPENAI, "", "", "").listConfig)
        assertNotNull(LlmFields(Provider.OPENAI, "", "sk", "").listConfig)
        assertNull(LlmFields(Provider.CUSTOM, "", "", "").listConfig)
    }

    @Test fun switchingServicePicksThatServicesDefaultModel() {
        val f = LlmFields(Provider.OPENROUTER, "", "sk-or", "google/gemini-3.8-flash").withProvider(Provider.ANTHROPIC)
        assertEquals(Provider.ANTHROPIC, f.provider)
        assertEquals("claude-opus-5-5", f.model)
        assertEquals("", f.apiKey)
    }
}
