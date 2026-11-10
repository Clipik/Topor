package app.topor.core.llm

import app.topor.core.domain.Category
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Claude goes through Anthropic's own Messages API, not the OpenAI-compatible shim. */
class AnthropicBackendTest {
    private lateinit var server: MockWebServer

    @Before fun start() { server = MockWebServer().also { it.start() } }
    @After fun stop() { server.shutdown() }

    private fun client(model: String = "claude-opus-5-5") =
        LlmClient(LlmConfig(server.url("/").toString().trimEnd('/'), "sk-ant-test", model, Provider.ANTHROPIC))

    /** The SDK picks the header (x-api-key or a bearer token); either way the key must arrive. */
    private fun assertKeySent(req: okhttp3.mockwebserver.RecordedRequest) {
        assertTrue(req.getHeader("x-api-key") == "sk-ant-test" || req.getHeader("Authorization") == "Bearer sk-ant-test")
    }

    private fun message(text: String, stopReason: String = "end_turn"): MockResponse {
        val escaped = Json.encodeToString(kotlinx.serialization.serializer<String>(), text)
        return MockResponse().setHeader("content-type", "application/json").setBody(
            """{"id":"msg_1","type":"message","role":"assistant","model":"claude-opus-5-5",
              "content":[{"type":"thinking","thinking":"","signature":"sig"},{"type":"text","text":$escaped}],
              "stop_reason":"$stopReason","stop_sequence":null,
              "usage":{"input_tokens":10,"output_tokens":5}}""",
        )
    }

    @Test fun classifyUsesMessagesApiWithLowEffortAndFallbacks() {
        server.enqueue(message("""{"item":"сапборд","category":"развлечения","life_months":48}"""))
        val res = client().classify("сап борд", listOf("туктук"))

        assertEquals(LlmResult.Ok(Classification("сапборд", Category.FUN, 48)), res)
        val req = server.takeRequest()
        assertTrue(req.path!!.startsWith("/v1/messages"))
        assertKeySent(req)
        assertTrue(req.getHeader("anthropic-beta")!!.contains("server-side-fallback-2026-07-01"))
        val body = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertEquals("claude-opus-5-5", body["model"]!!.jsonPrimitive.content)
        assertEquals("default", body["fallbacks"]!!.jsonPrimitive.content)
        assertEquals("low", body["output_config"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
        assertFalse("sampling parameters are rejected by current models", "temperature" in body)
        assertTrue(body["messages"].toString().contains("сап борд"))
    }

    @Test fun olderModelGetsNeitherEffortNorFallbacks() {
        server.enqueue(message("""{"item":"кофе","category":"еда вне дома"}"""))
        client("claude-haiku-4-5").classify("кофе", emptyList())
        val req = server.takeRequest()
        val body = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertFalse("output_config" in body)
        assertFalse("fallbacks" in body)
        assertNull(req.getHeader("anthropic-beta"))
    }

    @Test fun receiptSendsTheImageBeforeTheInstructions() {
        server.enqueue(message("""{"store":"Big C","category":"продукты","total":40,"items":[{"name":"свёкла","qty":1,"price":40}]}"""))
        val res = client().readReceipt(byteArrayOf(1, 2, 3))

        assertEquals("Big C", (res as LlmResult.Ok).value.store)
        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        val content = body["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray
        assertEquals("image", content[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("AQID", content[0].jsonObject["source"]!!.jsonObject["data"]!!.jsonPrimitive.content)
        assertEquals("text", content[1].jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test fun refusalIsAFailureNotAnAnswer() {
        server.enqueue(message("", stopReason = "refusal"))
        val res = client().classify("кофе", emptyList())
        assertTrue(res is LlmResult.Fail)
        assertTrue((res as LlmResult.Fail).reason.contains("отказ"))
    }

    @Test fun badKeyBecomesFailWithStatus() {
        server.enqueue(
            MockResponse().setResponseCode(401).setHeader("content-type", "application/json")
                .setBody("""{"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"}}"""),
        )
        val res = client().classify("кофе", emptyList())
        assertTrue((res as LlmResult.Fail).reason.contains("401"))
    }

    @Test fun modelListComesFromTheModelsApi() {
        server.enqueue(
            MockResponse().setHeader("content-type", "application/json").setBody(
                """{"data":[
                  {"type":"model","id":"claude-haiku-5-5","display_name":"Claude Haiku 5.5","created_at":"2026-06-01T00:00:00Z"},
                  {"type":"model","id":"claude-opus-5-5","display_name":"Claude Opus 5.5","created_at":"2026-08-01T00:00:00Z"}
                ],"has_more":false,"first_id":"claude-haiku-5-5","last_id":"claude-opus-5-5"}""",
            ),
        )
        val res = client().listModels()
        val list = (res as LlmResult.Ok).value
        assertEquals(setOf("claude-haiku-5-5", "claude-opus-5-5"), list.map { it.id }.toSet())
        assertEquals("Claude Opus 5.5", list.first { it.id == "claude-opus-5-5" }.label)
        assertKeySent(server.takeRequest())
    }
}
