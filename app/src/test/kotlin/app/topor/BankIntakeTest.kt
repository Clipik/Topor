package app.topor

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.topor.core.bank.Bank
import app.topor.core.bank.BankSpend
import app.topor.core.domain.Currency
import app.topor.core.bank.SpendSource
import app.topor.core.domain.Category
import app.topor.core.llm.Provider
import app.topor.data.LlmFields
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BankIntakeTest {
    private val app get() = ApplicationProvider.getApplicationContext<App>()
    private val repo get() = app.repository
    private val t = LocalDateTime.of(2026, 11, 16, 14, 2)
    private lateinit var server: MockWebServer

    @Before fun start() { server = MockWebServer().also { it.start() } }
    @After fun stop() { server.shutdown() }

    private fun reply(content: String): MockResponse {
        val escaped = Json.encodeToString(kotlinx.serialization.serializer<String>(), content)
        return MockResponse().setBody("""{"choices":[{"message":{"role":"assistant","content":$escaped}}]}""")
    }

    private fun useServer() = runBlocking {
        repo.settings.setLlm(LlmFields(Provider.CUSTOM, server.url("/v1").toString(), "sk-test", "some-model"))
    }

    private fun inbox() = runBlocking { repo.inbox.first() }

    @Test fun notSpendWritesNothingAndAsksNoModel() = runBlocking {
        useServer()
        app.bankIntake.handle(Bank.SBER, SpendSource.PUSH, "Поступление 5 000р от Иван И.", t)
        assertTrue(inbox().isEmpty())
        assertEquals(0, server.requestCount)
    }

    @Test fun spendBecomesACard() = runBlocking {
        app.bankIntake.handle(Bank.SBER, SpendSource.PUSH, "Покупка 1 250р PYATEROCHKA Баланс: 10 000р", t)
        assertEquals(1250.0, inbox().single().amount!!, 0.001)
    }

    @Test fun unknownWithFailingLlmKeepsUnparsedCard() = runBlocking {
        useServer()
        repeat(3) { server.enqueue(MockResponse().setResponseCode(500)) }
        val text = "Списание по счёту на сумму сто рублей"
        app.bankIntake.handle(Bank.VTB, SpendSource.PUSH, text, t)
        val card = inbox().single()
        assertNull(card.amount)
        assertEquals(text, card.text)
    }

    @Test fun unknownWithoutLlmKeepsUnparsedCard() = runBlocking {
        app.bankIntake.handle(Bank.VTB, SpendSource.SMS, "Списание по счёту на сумму сто рублей", t)
        assertNull(inbox().single().amount)
    }

    @Test fun unknownTheModelCallsNotASpendIsDropped() = runBlocking {
        useServer()
        server.enqueue(reply("""{"spend": false}"""))
        app.bankIntake.handle(Bank.VTB, SpendSource.PUSH, "Списание по счёту на сумму сто рублей", t)
        assertTrue(inbox().isEmpty())
    }

    @Test fun unknownTheModelReadsBecomesACard() = runBlocking {
        useServer()
        server.enqueue(reply("""{"spend": true, "amount": 100, "currency": "RUB", "merchant": "Магнит", "transfer": false}"""))
        app.bankIntake.handle(Bank.VTB, SpendSource.PUSH, "Списание по счёту на сумму сто рублей Магнит", t)
        val card = inbox().single()
        assertEquals(100.0, card.amount!!, 0.001)
        assertEquals("Магнит", card.merchant)
    }

    @Test fun unreadIsSavedBeforeTheModelAnswers() = runBlocking {
        useServer()
        server.enqueue(
            reply("""{"spend": true, "amount": 100, "currency": "RUB", "merchant": "Магнит", "transfer": false}""")
                .setHeadersDelay(2, java.util.concurrent.TimeUnit.SECONDS),
        )
        val saved = kotlinx.coroutines.CompletableDeferred<Unit>()
        val job = launch(kotlinx.coroutines.Dispatchers.IO) {
            app.bankIntake.handle(Bank.VTB, SpendSource.SMS, "Списание по счёту на сумму сто рублей Магнит", t) { saved.complete(Unit) }
        }
        kotlinx.coroutines.withTimeout(1_500) { saved.await() }
        assertNull(inbox().single().amount)
        job.join()
        val card = inbox().single()
        assertEquals(100.0, card.amount!!, 0.001)
        assertEquals("Магнит", card.merchant)
    }

    @Test fun resolverNamesUnknownShops() = runBlocking {
        repo.intake(BankSpend(300.0, Currency.RUB, "KOFEMANIA", null, t, Bank.SBER, false), SpendSource.PUSH, "x")
        useServer()
        server.enqueue(reply("""{"item":"кофемания","category":"еда вне дома"}"""))
        app.resolver.run()
        val card = inbox().single()
        assertTrue(card.resolved)
        assertEquals("кофемания", card.item)
        assertEquals(Category.FOOD_OUT, card.category)
    }
}
