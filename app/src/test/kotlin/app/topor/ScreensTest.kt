package app.topor

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.topor.core.domain.Category
import app.topor.core.domain.Currency
import app.topor.core.domain.Expense
import app.topor.core.domain.Rates
import app.topor.core.domain.SubItem
import app.topor.core.domain.TopUp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Opens every secondary screen with real data behind it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val repo get() = ApplicationProvider.getApplicationContext<App>().repository
    private val r = Rates(100.0, 35.0)
    private val today: LocalDate = LocalDate.now()
    private fun shown(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun shownDescription(text: String) = rule.onAllNodes(hasContentDescription(text)).fetchSemanticsNodes().isNotEmpty()

    @Before fun seed() = runBlocking {
        repo.settings.setRates(r, today)
        repo.addTopUp(TopUp(date = today.minusDays(9), amount = 35_000.0, currency = Currency.THB, rates = r))
        for (i in 0..9) {
            repo.addExpense(
                Expense(date = today.minusDays(i.toLong()), amount = 350.0, currency = Currency.THB, rates = r, title = "обед", item = "обед", category = Category.FOOD_OUT),
            )
        }
        repo.addExpense(
            Expense(
                date = today, amount = 52.5, currency = Currency.THB, rates = r, title = "Big C", item = "bigc", category = Category.GROCERIES,
                subItems = listOf(SubItem("свёкла", 1.0, 40.0), SubItem("ручка шариковая", 1.0, 12.5)),
            ),
        )
        Unit
    }

    private fun open(menuItem: String) {
        rule.onNodeWithContentDescription("Меню").performClick()
        rule.onNodeWithText(menuItem).performClick()
    }

    @Test fun historyListsExpensesAndReceiptLines() {
        open("История")
        rule.waitUntil(10_000) { shown("Big C") }
        rule.onNodeWithText("Сегодня").assertIsDisplayed()
        rule.onNodeWithText("2 позиции").performClick()
        rule.waitUntil(10_000) { shown("свёкла") && shown("ручка шариковая") }
    }

    @Test fun editingAnExpenseChangesIt() {
        open("История")
        rule.waitUntil(10_000) { shown("Big C") }
        rule.onNodeWithText("Big C").performClick()
        rule.waitUntil(10_000) { shown("Позиции чека") }
        rule.onNodeWithText("продукты").performClick()
        rule.onNodeWithText("прочее").performScrollTo().performClick()
        rule.onNodeWithText("Сохранить").performClick()
        rule.waitUntil(10_000) {
            runBlocking { repo.expenses.first() }.first { it.title == "Big C" }.category == Category.OTHER
        }
    }

    @Test fun chartShowsForecastFromBudgetAndPace() {
        open("График")
        // 35 000 − 10×350 − 52,5 = 31 447,5 left at (3 500 + 52,5) / 10 a day → 88 days.
        rule.waitUntil(10_000) { shown("Хватит на 88 дней") }
        rule.onNodeWithText("По категориям").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("7 дней").performScrollTo().performClick()
        rule.waitForIdle()
    }

    @Test fun settingsShowBalanceAndAllSections() {
        open("Настройки")
        rule.waitUntil(10_000) { shown("Осталось") }
        for (section in listOf("Курс валют", "Запас денег", "Распознавание трат и чеков", "Резервная копия", "Политика конфиденциальности →")) {
            rule.onNodeWithText(section).performScrollTo().assertIsDisplayed()
        }
    }

    @Test fun recurringPaymentIsAddedAndWrittenDownOnItsDay() {
        open("Постоянные траты")
        rule.waitUntil(10_000) { shown("Аренда, подписки") }
        rule.onNodeWithText("Добавить").performClick()
        rule.waitUntil(10_000) { shown("Новый платёж") }
        val fields = rule.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("Аренда")
        fields[1].performTextInput("12000")
        rule.onNodeWithText("Сохранить").performClick()

        // Back on the list, and today's payment is already an expense.
        rule.waitUntil(10_000) { shown("каждый месяц · следующий") }
        val rent = runBlocking { repo.expenses.first() }.single { it.title == "Аренда" }
        assertEquals(12_000.0, rent.amount, 1e-9)
        assertEquals(Category.HOUSING, rent.category)
        assertEquals(today, rent.date)
        assertEquals(1, rent.lifeMonths)
        assertEquals(today.plusMonths(1), runBlocking { repo.recurring.first() }.single().next)

        // Opening the main screen again must not write it twice.
        rule.onNodeWithContentDescription("Назад").performClick()
        rule.waitUntil(10_000) { shown("Хватит") || shownDescription("Меню") }
        runBlocking { repo.postDueRecurring(today) }
        assertEquals(1, runBlocking { repo.expenses.first() }.count { it.title == "Аренда" })
    }

    @Test fun staleRatesOfferUpdateAndLater() {
        runBlocking { repo.settings.setRates(r, today.minusDays(8)) }
        rule.waitUntil(10_000) { shown("Обновить курс от") }
        rule.onNodeWithText("Позже").performClick()
        rule.waitUntil(10_000) { !shown("Обновить курс от") }
        assertEquals(today, runBlocking { repo.settings.bannerDismissed.first() })
    }

    @Test fun balanceIsCorrectedWithThePencil() {
        open("Настройки")
        // 35 000 − 10×350 − 52,5 = 31 447,5
        rule.waitUntil(10_000) { shown("Осталось 31 447,50") }
        rule.onNodeWithContentDescription("Исправить запас").performClick()
        rule.waitUntil(10_000) { shown("Сколько денег сейчас") }
        rule.onNode(hasSetTextAction() and hasText("31447,5")).performTextReplacement("30000")
        rule.onNode(hasText("Сохранить") and hasAnyAncestor(isDialog())).performClick()
        rule.waitUntil(10_000) { shown("Осталось 30 000") }
        val topUps = runBlocking { repo.topUps.first() }
        assertEquals(2, topUps.size)
        assertEquals(-1447.5, topUps.last().amount, 1e-9)
        assertEquals(11, runBlocking { repo.expenses.first() }.size)
    }

    @Test fun backupRestoreReplacesEverything() = runBlocking {
        val backup = repo.snapshot()
        assertEquals(11, backup.expenses.size)
        repo.deleteExpense(backup.expenses.first().id)
        repo.addExpense(backup.expenses.last().copy(title = "лишняя"))
        repo.restore(backup)
        val after = repo.snapshot()
        assertEquals(backup.expenses.map { it.copy(id = 0) }.toSet(), after.expenses.map { it.copy(id = 0) }.toSet())
        assertEquals(1, after.topUps.size)
        assertEquals(r, after.rates)
    }
}
