package app.topor.core.llm

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/** Busy services (Gemini's 503 "overloaded") and slow thinking models. */
class ResilienceTest {
    private lateinit var server: MockWebServer

    @Before fun start() { server = MockWebServer().also { it.start() } }
    @After fun stop() { server.shutdown() }

    private fun client(provider: Provider = Provider.GEMINI, http: OkHttpClient = defaultHttp()) =
        LlmClient(LlmConfig(server.url("/v1beta/openai").toString(), "key", "gemini-3.8-flash", provider), http, retryDelaysMs = listOf(0, 0))

    private fun ok(content: String): MockResponse {
        val escaped = Json.encodeToString(kotlinx.serialization.serializer<String>(), content)
        return MockResponse().setBody("""{"choices":[{"message":{"content":$escaped}}]}""")
    }

    private val classification = """{"item":"кофе","category":"еда вне дома"}"""
    private val overloaded = """[{"error":{"code":503,"message":"The model is overloaded. Please try again later.","status":"UNAVAILABLE"}}]"""

    @Test fun overloadedServiceIsRetriedUntilItAnswers() {
        server.enqueue(MockResponse().setResponseCode(503).setBody(overloaded))
        server.enqueue(MockResponse().setResponseCode(503).setBody(overloaded))
        server.enqueue(ok(classification))
        assertTrue(client().classify("кофе", emptyList()) is LlmResult.Ok)
        assertEquals(3, server.requestCount)
    }

    @Test fun rateLimitAndGatewayErrorsAreRetriedToo() {
        server.enqueue(MockResponse().setResponseCode(429))
        server.enqueue(MockResponse().setResponseCode(502))
        server.enqueue(ok(classification))
        assertTrue(client().classify("кофе", emptyList()) is LlmResult.Ok)
    }

    @Test fun afterThreeAttemptsTheServicesOwnMessageIsShown() {
        repeat(3) { server.enqueue(MockResponse().setResponseCode(503).setBody(overloaded)) }
        val r = client().classify("кофе", emptyList()) as LlmResult.Fail
        assertEquals(3, server.requestCount)
        assertTrue(r.reason, r.reason.contains("503"))
        assertTrue(r.reason, r.reason.contains("The model is overloaded"))
    }

    @Test fun clientErrorsAreNotRetriedAndExplainThemselves() {
        server.enqueue(
            MockResponse().setResponseCode(400)
                .setBody("""{"error":{"code":400,"message":"User location is not supported for the API use.","status":"FAILED_PRECONDITION"}}"""),
        )
        val r = client().classify("кофе", emptyList()) as LlmResult.Fail
        assertEquals(1, server.requestCount)
        assertTrue(r.reason, r.reason.contains("User location is not supported"))
    }

    @Test fun timeoutSaysTheServiceDidNotAnswerAndIsNotRetried() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val fast = OkHttpClient.Builder().readTimeout(300, TimeUnit.MILLISECONDS).build()
        val r = client(http = fast).classify("кофе", emptyList()) as LlmResult.Fail
        assertEquals("a slow model is not hit again and again", 1, server.requestCount)
        assertTrue(r.reason, r.reason.contains("не ответил"))
    }

    @Test fun geminiThinksLittleForANameAndModeratelyForAReceipt() {
        server.enqueue(ok(classification))
        client().classify("кофе", emptyList())
        val classify = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("low", classify["reasoning_effort"]!!.jsonPrimitive.content)

        server.enqueue(ok("""{"store":"x","total":10,"items":[]}"""))
        client().readReceipt(byteArrayOf(1))
        val receipt = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("medium", receipt["reasoning_effort"]!!.jsonPrimitive.content)
    }

    @Test fun otherServicesGetNoReasoningEffort() {
        // Non-reasoning OpenAI models reject the field, and OpenRouter or a custom server may not know it.
        for (p in listOf(Provider.OPENAI, Provider.OPENROUTER, Provider.CUSTOM)) {
            server.enqueue(ok(classification))
            client(p).classify("кофе", emptyList())
            val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
            assertFalse(p.name, "reasoning_effort" in body)
        }
    }

    @Test fun modelListIsRetriedWhenBusy() {
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setBody("""{"data":[{"id":"models/gemini-3.8-flash"}]}"""))
        assertEquals(listOf("gemini-3.8-flash"), (client().listModels() as LlmResult.Ok).value.map { it.id })
    }
}
