package app.topor

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.topor.core.bank.Bank
import app.topor.core.bank.BankSpend
import app.topor.core.bank.SpendSource
import app.topor.core.domain.Category
import app.topor.core.domain.Currency
import app.topor.core.domain.Expense
import app.topor.core.domain.Period
import app.topor.core.domain.Rates
import app.topor.core.domain.Recurring
import app.topor.core.domain.SubItem
import app.topor.core.domain.TopUp
import app.topor.core.llm.Provider
import app.topor.data.LlmFields
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/** Renders the main screens to PNG files in app/build/screens, to look at the design without a phone. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val repo get() = ApplicationProvider.getApplicationContext<App>().repository
    private fun shown(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun shot(name: String) {
        rule.waitForIdle()
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun open(menuItem: String) {
        rule.onNodeWithContentDescription("Меню").performClick()
        rule.onNodeWithText(menuItem).performClick()
    }

    @Test fun renderMainScreens() {
        val r = Rates(92.0, 34.5)
        val today = LocalDate.now()
        runBlocking {
            repo.settings.setRates(r, today.minusDays(8))
            repo.saveRecurring(Recurring(title = "Аренда", amount = 12_000.0, currency = Currency.THB, category = Category.HOUSING, period = Period.MONTH, start = today.minusDays(5)))
            repo.saveRecurring(Recurring(title = "Spotify", amount = 3.0, currency = Currency.USD, category = Category.FUN, period = Period.MONTH, start = today.plusDays(9)))
            repo.settings.setLlm(LlmFields(Provider.ANTHROPIC))
            repo.addTopUp(TopUp(date = today.minusDays(20), amount = 90_000.0, currency = Currency.THB, rates = r))
            for (i in 0..20) {
                repo.addExpense(Expense(date = today.minusDays(i.toLong()), amount = 15.0, currency = Currency.THB, rates = r, title = "сонгтео", item = "туктук", category = Category.TRANSPORT))
                repo.addExpense(Expense(date = today.minusDays(i.toLong()), amount = (180 + (i * 37) % 240).toDouble(), currency = Currency.THB, rates = r, title = "обед", item = "обед", category = Category.FOOD_OUT))
                if (i % 3 == 0) repo.addExpense(Expense(date = today.minusDays(i.toLong()), amount = 60.0, currency = Currency.THB, rates = r, title = "кофе", item = "кофе", category = Category.FOOD_OUT))
            }
            repo.addExpense(Expense(date = today.minusDays(12), amount = 1200.0, currency = Currency.USD, rates = r, title = "ноутбук", item = "ноутбук", category = Category.TECH, lifeMonths = 60))
            repo.addExpense(
                Expense(
                    date = today, amount = 187.5, currency = Currency.THB, rates = r, title = "Big C", item = "bigc", category = Category.GROCERIES,
                    subItems = listOf(SubItem("свёкла 1 кг", 1.0, 40.0), SubItem("ручка шариковая", 1.0, 12.5), SubItem("рис жасмин 5 кг", 1.0, 135.0)),
                ),
            )
        }
        rule.waitUntil(10_000) { !shown("Задайте курс валют") }
        shot("1-amount-empty")

        rule.onNode(hasSetTextAction()).performTextInput("15")
        shot("2-amount-typed")

        rule.onNodeWithContentDescription("Далее").performClick()
        rule.waitUntil(10_000) { shown("сонгтео") && shown("транспорт") }
        shot("3-what-suggestion")

        rule.onNodeWithContentDescription("Сохранить").performClick()
        rule.waitUntil(10_000) { shown("Добавлено") }
        shot("4-amount-added")

        rule.onNodeWithContentDescription("Повторить трату").performClick()
        rule.waitUntil(10_000) { shown("Частые") }
        shot("5-repeat-sheet")
        rule.onNodeWithText("Частые").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("кофе").performClick()
        rule.waitUntil(10_000) { !shown("Частые") }

        open("История")
        rule.waitUntil(10_000) { shown("Big C") }
        shot("6-history")
        rule.onNodeWithContentDescription("Назад").performClick()

        open("График")
        rule.waitUntil(10_000) { shown("Хватит на") }
        shot("7-chart")
        rule.onNodeWithContentDescription("Назад").performClick()

        open("Постоянные траты")
        rule.waitUntil(10_000) { shown("Spotify") }
        shot("7b-recurring")
        rule.onNodeWithText("Аренда").performClick()
        rule.waitUntil(10_000) { shown("Следующий платёж") }
        shot("7c-recurring-edit")
        rule.onNodeWithContentDescription("Назад").performClick()
        rule.waitUntil(10_000) { shown("Spotify") }
        rule.onNodeWithContentDescription("Назад").performClick()

        open("Настройки")
        rule.waitUntil(10_000) { shown("Осталось") }
        shot("8-settings")
        rule.onAllNodes(hasSetTextAction())[1].performTextInput("5")
        rule.waitUntil(10_000) { rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("Сохранено")).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(1000)
        shot("8b-rates-saved")

        rule.onNodeWithText("Распознавание трат и чеков").performScrollTo()
        rule.onNodeWithText("Проверить").performScrollTo()
        shot("9-llm-settings")
        // Claude without a key: the picker shows the recommended models and calls no service.
        rule.onNodeWithText("Claude Opus 5.5").performClick()
        rule.waitUntil(10_000) { shown("Введите ключ") }
        rule.waitForIdle()
        java.io.File("build/screens/10-model-picker.png").outputStream().use {
            rule.onNode(androidx.compose.ui.test.isDialog()).captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun renderReceiptSource() {
        rule.onNodeWithContentDescription("Загрузить чек").performClick()
        rule.waitUntil(10_000) { shown("Галерея") }
        rule.waitForIdle()
        java.io.File("build/screens/4b-receipt-source.png").outputStream().use {
            rule.onNode(androidx.compose.ui.test.isDialog()).captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}

/** A receipt being read, and one waiting for internet. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-420dpi", application = TestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReceiptScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun shown(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun shot(name: String) {
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun renderReceiptBeingRead() {
        val app = ApplicationProvider.getApplicationContext<App>()
        ReceiptWork(app)
        runBlocking {
            app.repository.settings.setLlm(LlmFields(Provider.CUSTOM, "http://localhost/v1", "sk-test", "vision-model"))
            app.repository.enqueueReceipt(byteArrayOf(1, 2, 3))
        }
        rule.waitUntil(10_000) { shown("Чеков в очереди: 1") }
        rule.onNodeWithText("Чеков в очереди: 1").performClick()
        rule.waitUntil(10_000) { shown("Распознаю") }
        shot("4c-receipt-reading")
        rule.waitUntil(15_000) { shown("Жду интернета") }
        shot("4d-receipt-waiting")
    }
}

/** A scenario of its own: each needs the app just installed. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NewEntryScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val repo get() = ApplicationProvider.getApplicationContext<App>().repository
    private fun shown(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun shot(name: String) {
        rule.waitForIdle()
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun open(menuItem: String) {
        rule.onNodeWithContentDescription("Меню").performClick()
        rule.onNodeWithText(menuItem).performClick()
    }

    @Test fun renderRecurringSwitch() {
        runBlocking { repo.settings.setRates(Rates(92.0, 34.5), LocalDate.now()) }
        rule.waitUntil(10_000) { !shown("Задайте курс валют") }
        rule.onNode(hasSetTextAction()).performTextInput("599")
        rule.onNodeWithContentDescription("Далее").performClick()
        rule.waitUntil(10_000) { shown("Постоянная трата") }
        rule.onNode(hasSetTextAction()).performTextInput("интернет")
        rule.waitUntil(10_000) { shown("связь") }
        rule.onNodeWithText("Постоянная трата").performClick()
        rule.waitUntil(10_000) { shown("каждый месяц") }
        shot("3b-what-recurring")

    }

    @Test fun renderBankInbox() {
        val now = LocalDate.now().atTime(14, 2)
        fun spend(merchant: String, amount: Double) = BankSpend(amount, Currency.RUB, merchant, "1234", now, Bank.SBER, transfer = false)
        runBlocking {
            repo.settings.setRates(Rates(92.0, 34.5), LocalDate.now())
            repo.intake(spend("PYATEROCHKA", 1250.0), SpendSource.PUSH, "x")
            repo.intake(spend("APTEKA 36.6", 540.0), SpendSource.PUSH, "x")
            repo.intake(spend("METRO", 75.0), SpendSource.SMS, "x")
        }
        rule.waitUntil(10_000) { shown("3 из банка") }
        rule.onNodeWithText("3 из банка").performClick()
        rule.waitUntil(10_000) { shown("PYATEROCHKA") }
        shot("11-bank-inbox")
    }
}
