package app.topor

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.topor.core.domain.Category
import app.topor.core.domain.Currency
import app.topor.core.domain.Expense
import app.topor.core.domain.Rates
import app.topor.core.llm.Provider
import app.topor.data.LlmFields
import app.topor.data.ReceiptWorker
import app.topor.data.Secrets
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate

/** The simulated device has no Android Keystore, so the key is kept as is. */
class TestApp : App() {
    override fun secrets(): Secrets = object : Secrets {
        override fun encrypt(plain: String) = plain
        override fun decrypt(stored: String) = stored
    }
}

/** Receipts and background categorization against a fake OpenAI-compatible server. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = TestApp::class)
class ReceiptFlowTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private lateinit var server: MockWebServer
    private lateinit var work: ReceiptWork
    private val app get() = ApplicationProvider.getApplicationContext<App>()
    private val repo get() = app.repository
    private fun shown(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun expenses(): List<Expense> = runBlocking { repo.expenses.first() }

    private fun reply(content: String): MockResponse {
        val escaped = content.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
        return MockResponse().setBody("""{"choices":[{"message":{"content":"$escaped"}}]}""")
    }

    @Before fun start() {
        server = MockWebServer().also { it.start() }
        work = ReceiptWork(app)
        runBlocking {
            repo.settings.setRates(Rates(92.0, 34.5), LocalDate.now())
            repo.settings.setLlm(LlmFields(Provider.CUSTOM, server.url("/v1").toString(), "sk-test", "vision-model"))
        }
    }

    @After fun stop() = server.shutdown()

    @Test fun queuedReceiptIsRecognizedCheckedAndSavedWithItsLines() {
        // Lines add up to 52.5, the total says 187.5: the user must be warned.
        server.enqueue(
            reply("""{"store":"Big C","category":"продукты","date":"${LocalDate.now()}","currency":"THB","total":187.5,
                |"items":[{"name":"свёкла 1 кг","qty":1,"price":40},{"name":"ручка шариковая","qty":1,"price":12.5}]}""".trimMargin()),
        )
        val id = runBlocking { repo.enqueueReceipt(byteArrayOf(1, 2, 3)) }

        rule.waitUntil(10_000) { shown("Чеков в очереди: 1") }
        rule.onNodeWithText("Чеков в очереди: 1").performClick()
        rule.waitUntil(10_000) { shown("Приложение можно свернуть или закрыть") && work.queued(id) }
        work.internetAppears(id)

        rule.waitUntil(15_000) { shown("Big C") && shown("свёкла 1 кг") }
        assertTrue(shown("Сумма позиций не сходится с итогом"))
        assertTrue(server.takeRequest().body.readUtf8().contains("data:image/jpeg;base64,AQID"))

        rule.onNodeWithText("Сохранить").performClick()
        rule.waitUntil(10_000) { shown("Чеков в очереди").not() && expenses().size == 1 }

        val e = expenses().single()
        assertEquals("Big C", e.title)
        assertEquals(187.5, e.amount, 1e-9)
        assertEquals(Currency.THB, e.currency)
        assertEquals(Category.GROCERIES, e.category)
        assertEquals(listOf("свёкла 1 кг", "ручка шариковая"), e.subItems.map { it.name })
        assertEquals(Rates(92.0, 34.5), e.rates)
        // The photo leaves the queue once the expense is saved.
        // shown() goes first: it is what lets the device run the queued save; runBlocking alone would starve it.
        rule.waitUntil(10_000) { !shown("Чеков в очереди") && runBlocking { repo.pendingReceipt(id) } == null }
    }

    @Test fun receiptReadWithNoScreenOpenWaitsToBeCheckedAndIsNotReadAgain() {
        server.enqueue(reply("""{"store":"Big C","category":"продукты","date":null,"currency":null,"total":40,"items":[]}"""))
        val id = runBlocking { repo.enqueueReceipt(byteArrayOf(1, 2, 3)).also { ReceiptWorker.start(app, it) } }
        rule.activityRule.scenario.moveToState(Lifecycle.State.DESTROYED)
        work.internetAppears(id)
        val deadline = System.currentTimeMillis() + 15_000
        while (!work.finished(id) && System.currentTimeMillis() < deadline) Thread.sleep(50)

        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitUntil(10_000) { shown("Распознано чеков: 1") }
            assertTrue(!shown("Чеков в очереди"))
            rule.onNodeWithText("Распознано чеков: 1").performClick()
            rule.waitUntil(10_000) { shown("Big C") && shown("Сохранить") }
            assertEquals(1, server.requestCount)
            // What the receipt did not say is settled when it is read.
            assertEquals(LocalDate.now(), runBlocking { repo.pendingReceipt(id) }?.result?.date)
        }
    }

    @Test fun receiptWithoutInternetWaitsForItAndIsReadWhenItAppears() {
        server.enqueue(reply("""{"store":"Big C","category":"продукты","date":null,"currency":"THB","total":40,"items":[]}"""))
        val id = runBlocking { repo.enqueueReceipt(byteArrayOf(1, 2, 3)) }
        rule.waitUntil(10_000) { shown("Чеков в очереди: 1") }
        rule.onNodeWithText("Чеков в очереди: 1").performClick()
        rule.waitUntil(15_000) { shown("Жду интернета") }
        assertEquals(0, server.requestCount)
        work.internetAppears(id)
        rule.waitUntil(15_000) { shown("Big C") }
    }

    @Test fun receiptLeftUnreadIsPickedUpWhenTheAppIsOpenedAgain() {
        val id = runBlocking { repo.enqueueReceipt(byteArrayOf(1, 2, 3)) }
        rule.waitUntil(10_000) { shown("Чеков в очереди: 1") }
        assertTrue(!work.queued(id))
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitUntil(10_000) { shown("Чеков в очереди: 1") && work.queued(id) }
    }

    @Test fun failedRecognitionKeepsThePhotoInTheQueue() {
        // A busy service is tried three times before the app gives up.
        repeat(3) { server.enqueue(MockResponse().setResponseCode(500)) }
        val id = runBlocking { repo.enqueueReceipt(byteArrayOf(1, 2, 3)) }

        rule.waitUntil(10_000) { shown("Чеков в очереди: 1") }
        rule.onNodeWithText("Чеков в очереди: 1").performClick()
        rule.waitUntil(10_000) { shown("Распознаю") && work.queued(id) }
        work.internetAppears(id)
        rule.waitUntil(15_000) { shown("Не удалось распознать") }
        assertTrue(shown("Ошибка API 500"))

        rule.onNodeWithText("Позже").performClick()
        rule.waitUntil(10_000) { shown("Чеков в очереди: 1") }
        assertEquals(true, runBlocking { repo.pendingReceipt(id) }?.failed)
        assertTrue(expenses().isEmpty())
    }

    @Test fun expenseEnteredOfflineIsCategorizedLaterWithoutServiceLife() {
        server.enqueue(reply("""{"item":"сапборд","category":"развлечения","life_months":48}"""))
        runBlocking {
            repo.addExpense(
                Expense(date = LocalDate.now(), amount = 12_000.0, currency = Currency.THB, rates = Rates(92.0, 34.5), title = "доска для сапа", item = "доскадлясапа", category = Category.NONE, resolved = false),
            )
            app.resolver.run()
        }
        val e = expenses().single()
        assertEquals("сапборд", e.item)
        assertEquals(Category.FUN, e.category)
        assertTrue(e.resolved)
        assertNull("service life is no longer kept", e.lifeMonths)
        assertNull(e.suggestedLife)
        // The word is remembered: next time no model is needed.
        assertEquals("сапборд", runBlocking { repo.dictionary.first() }.exact("доска для сапа")?.item)
    }
}
