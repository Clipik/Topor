package app.topor

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.topor.core.bank.Bank
import app.topor.core.bank.BankSpend
import app.topor.core.bank.SpendSource
import app.topor.core.domain.Currency
import app.topor.core.domain.ExpenseSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class InboxScreenTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val repo get() = ApplicationProvider.getApplicationContext<App>().repository
    private val t = LocalDateTime.of(2026, 11, 16, 14, 2)
    private fun spend(merchant: String, amount: Double) = BankSpend(amount, Currency.RUB, merchant, "1234", t, Bank.SBER, transfer = false)
    private fun shown(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun expenses() = runBlocking { repo.expenses.first() }
    private fun inbox() = runBlocking { repo.inbox.first() }

    private fun twoCardsAndOpen() {
        runBlocking {
            repo.intake(spend("PYATEROCHKA", 1250.0), SpendSource.PUSH, "x")
            repo.intakeUnparsed(Bank.VTB, SpendSource.PUSH, "Списание на сумму сто рублей", t)
        }
        rule.waitUntil(5_000) { shown("2 из банка") }
        rule.onNodeWithText("2 из банка").performClick()
        rule.waitUntil(5_000) { shown("PYATEROCHKA") }
    }

    @Test fun noticeShowsOnlyWithCards() {
        rule.waitForIdle()
        assertTrue(!shown("из банка"))
        twoCardsAndOpen()
        assertTrue(shown("не разобрано"))
    }

    @Test fun acceptMovesToLedger() {
        twoCardsAndOpen()
        rule.onAllNodesWithContentDescription("Принять")[0].performClick()
        rule.waitUntil(5_000) { expenses().isNotEmpty() }
        assertEquals(ExpenseSource.BANK, expenses().single().source)
        rule.waitUntil(5_000) { !shown("PYATEROCHKA") }
    }

    @Test fun dismissCreatesNothing() {
        twoCardsAndOpen()
        rule.onAllNodesWithContentDescription("Отклонить")[0].performClick()
        rule.waitUntil(5_000) { inbox().size == 1 }
        assertTrue(expenses().isEmpty())
    }

    @Test fun addAllSkipsUnread() {
        twoCardsAndOpen()
        rule.onNodeWithText("Добавить все (1)").performClick()
        rule.waitUntil(5_000) { expenses().size == 1 }
        rule.waitUntil(5_000) { inbox().size == 1 }
        assertEquals(null, inbox().single().amount)
    }

    @Test fun unreadCardIsFilledInByHand() {
        twoCardsAndOpen()
        rule.onNodeWithText("Списание на сумму сто рублей").performClick()
        rule.waitUntil(5_000) { shown("Трата из банка") }
        val fields = rule.onAllNodes(androidx.compose.ui.test.hasSetTextAction())
        fields[0].performTextInput("100")
        fields[1].performTextInput("Магнит")
        rule.onNodeWithText("Добавить").performClick()
        rule.waitUntil(5_000) { expenses().isNotEmpty() }
        val e = expenses().single()
        assertEquals(100.0, e.amount, 0.001)
        assertEquals("Магнит", e.title)
        assertEquals(ExpenseSource.BANK, e.source)
        rule.waitUntil(5_000) { inbox().size == 1 }
    }

    @Test fun likelyDuplicateNeedsItsOwnTap() {
        runBlocking {
            repo.addExpense(app.topor.core.domain.Expense(date = t.toLocalDate(), amount = 1250.0, currency = Currency.RUB, rates = null, title = "продукты", item = "продукты", category = app.topor.core.domain.Category.GROCERIES))
        }
        twoCardsAndOpen()
        assertTrue(!shown("Добавить все"))
        rule.onNodeWithText("Добавить всё равно").performClick()
        rule.waitUntil(5_000) { expenses().size == 2 }
    }

    @Test fun autoSwitchRemembersTheShop() {
        twoCardsAndOpen()
        rule.onAllNodes(hasContentDescription("Добавлять без подтверждения"))[0].performClick()
        rule.waitUntil(5_000) { runBlocking { repo.autoMerchants.first() } == setOf("pyaterochka") }
    }
}
