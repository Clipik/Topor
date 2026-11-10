package app.topor.core.llm

import app.topor.core.domain.Category
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LlmClientTest {
    private lateinit var server: MockWebServer

    @Before fun start() { server = MockWebServer().also { it.start() } }
    @After fun stop() { server.shutdown() }

    private fun client(suffix: String = "v1") =
        LlmClient(LlmConfig(server.url("/$suffix").toString(), "sk-test", "some-model"))

    private fun reply(content: String): MockResponse {
        val escaped = Json.encodeToString(kotlinx.serialization.serializer<String>(), content)
        return MockResponse().setBody("""{"choices":[{"message":{"role":"assistant","content":$escaped}}]}""")
    }

    @Test fun classifySendsChatCompletionAndParsesReply() {
        server.enqueue(reply("""{"item":"сапборд","category":"развлечения","life_months":48}"""))
        val res = client().classify("сап борд", listOf("туктук", "кофе"))

        assertEquals(LlmResult.Ok(Classification("сапборд", Category.FUN, 48)), res)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/v1/chat/completions", req.path)
        assertEquals("Bearer sk-test", req.getHeader("Authorization"))
        val body = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertEquals("some-model", body["model"]!!.jsonPrimitive.content)
        assertEquals(0.0, body["temperature"]!!.jsonPrimitive.content.toDouble(), 0.0)
        val text = body["messages"]!!.jsonArray.joinToString { it.toString() }
        assertTrue(text.contains("сап борд"))
        assertTrue(text.contains("туктук"))
        assertTrue(text.contains("развлечения"))
    }

    @Test fun trailingSlashInBaseUrlGivesTheSamePath() {
        server.enqueue(reply("""{"item":"кофе","category":"еда вне дома"}"""))
        client("v1/").classify("кофе", emptyList())
        assertEquals("/v1/chat/completions", server.takeRequest().path)
    }

    @Test fun readReceiptSendsImageAsDataUrl() {
        server.enqueue(reply("""{"store":"Big C","category":"продукты","total":40,"items":[{"name":"свёкла","qty":1,"price":40}]}"""))
        val res = client().readReceipt(byteArrayOf(1, 2, 3))

        assertTrue(res is LlmResult.Ok)
        assertEquals("Big C", (res as LlmResult.Ok).value.store)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("data:image/jpeg;base64,AQID"))
        assertTrue(body.contains("image_url"))
    }

    @Test fun httpErrorsBecomeFail() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"bad key"}}"""))
        val r1 = client().classify("кофе", emptyList())
        assertTrue(r1 is LlmResult.Fail)
        assertTrue((r1 as LlmResult.Fail).reason.contains("401"))

        server.enqueue(MockResponse().setResponseCode(500))
        assertTrue(client().classify("кофе", emptyList()) is LlmResult.Fail)
    }

    @Test fun brokenConnectionBecomesFail() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        assertTrue(client().classify("кофе", emptyList()) is LlmResult.Fail)
    }

    @Test fun emptyChoicesAndGarbageContentBecomeFail() {
        server.enqueue(MockResponse().setBody("""{"choices":[]}"""))
        assertTrue(client().classify("кофе", emptyList()) is LlmResult.Fail)
        server.enqueue(MockResponse().setBody("<html>gateway</html>"))
        assertTrue(client().classify("кофе", emptyList()) is LlmResult.Fail)
        server.enqueue(reply("я не знаю, что это"))
        assertTrue(client().classify("кофе", emptyList()) is LlmResult.Fail)
        server.enqueue(reply("на фото не чек"))
        assertTrue(client().readReceipt(byteArrayOf(1)) is LlmResult.Fail)
    }

    @Test fun malformedBaseUrlBecomesFail() {
        val bad = LlmClient(LlmConfig("not a url", "k", "m"))
        assertTrue(bad.classify("кофе", emptyList()) is LlmResult.Fail)
    }
}
