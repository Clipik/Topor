package app.topor.core.llm

import app.topor.core.bank.Bank
import app.topor.core.bank.BankSpend
import app.topor.core.domain.Currency
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime

class BankLlmTest {
    private lateinit var server: MockWebServer
    private val t = LocalDateTime.of(2026, 11, 16, 14, 2)

    @Before fun start() { server = MockWebServer().also { it.start() } }
    @After fun stop() { server.shutdown() }

    private fun client() = LlmClient(LlmConfig(server.url("/v1").toString(), "sk-test", "some-model"), retryDelaysMs = listOf(0L, 0L))

    private fun reply(content: String): MockResponse {
        val escaped = Json.encodeToString(kotlinx.serialization.serializer<String>(), content)
        return MockResponse().setBody("""{"choices":[{"message":{"role":"assistant","content":$escaped}}]}""")
    }

    @Test fun spendIsRead() {
        server.enqueue(reply("""{"spend": true, "amount": 100.0, "currency": "RUB", "merchant": "Магнит", "transfer": false}"""))
        val res = client().readBankMessage(Bank.VTB, "Списание сто рублей Магнит", t)
        assertEquals(LlmResult.Ok(BankSpend(100.0, Currency.RUB, "Магнит", null, t, Bank.VTB, transfer = false)), res)
        assertTrue(server.takeRequest().body.readUtf8().contains("Списание сто рублей Магнит"))
    }

    @Test fun notASpendIsOkNull() {
        server.enqueue(reply("""{"spend": false}"""))
        assertEquals(LlmResult.Ok(null), client().readBankMessage(Bank.VTB, "Ваш баланс 100р", t))
    }

    @Test fun junkFails() {
        server.enqueue(reply("не знаю"))
        assertTrue(client().readBankMessage(Bank.VTB, "x", t) is LlmResult.Fail)
    }

    @Test fun unsupportedCurrencyFails() {
        server.enqueue(reply("""{"spend": true, "amount": 10, "currency": "EUR", "merchant": "Louvre", "transfer": false}"""))
        assertTrue(client().readBankMessage(Bank.VTB, "x", t) is LlmResult.Fail)
    }
}
