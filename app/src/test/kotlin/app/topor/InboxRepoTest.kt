package app.topor

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.topor.core.bank.Bank
import app.topor.core.bank.BankSpend
import app.topor.core.bank.SpendSource
import app.topor.core.bank.merchantKey
import app.topor.core.domain.Category
import app.topor.core.domain.Currency
import app.topor.core.domain.DictEntry
import app.topor.core.domain.Expense
import app.topor.core.domain.ExpenseSource
import app.topor.data.Intake
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class InboxRepoTest {
    private val repo get() = ApplicationProvider.getApplicationContext<App>().repository
    private val t = LocalDateTime.of(2026, 11, 16, 14, 2)
    private val shop = BankSpend(1250.0, Currency.RUB, "PYATEROCHKA 6123", "1234", t, Bank.SBER, transfer = false)
    private val text = "Покупка 1 250р PYATEROCHKA 6123"

    private fun inbox() = runBlocking { repo.inbox.first() }
    private fun expenses() = runBlocking { repo.expenses.first() }
    private fun knowShop() = runBlocking { repo.learn(DictEntry("pyaterochka", "пятёрочка", Category.GROCERIES)) }

    @Test fun sameSpendTwiceMakesOneCard() = runBlocking {
        assertEquals(Intake.INBOX, repo.intake(shop, SpendSource.PUSH, text))
        assertEquals(Intake.DUPLICATE, repo.intake(shop.copy(time = t.plusMinutes(1)), SpendSource.SMS, text))
        assertEquals(Intake.DUPLICATE, repo.intake(shop, SpendSource.PUSH, text))
        assertEquals(1, inbox().size)
    }

    @Test fun knownMerchantGetsCategory() = runBlocking {
        knowShop()
        repo.intake(shop, SpendSource.PUSH, text)
        repo.intake(shop.copy(merchant = "NEW PLACE", amount = 10.0), SpendSource.PUSH, "x")
        val byMerchant = inbox().associateBy { it.merchant }
        val known = byMerchant.getValue("PYATEROCHKA 6123")
        assertTrue(known.resolved)
        assertEquals(Category.GROCERIES, known.category)
        assertEquals("пятёрочка", known.item)
        val unknown = byMerchant.getValue("NEW PLACE")
        assertFalse(unknown.resolved)
        assertEquals(Category.NONE, unknown.category)
    }

    @Test fun autoMerchantSkipsInbox() = runBlocking {
        knowShop()
        repo.setAutoMerchant(merchantKey(shop.merchant), true)
        assertEquals(setOf("pyaterochka"), repo.autoMerchants.first())
        assertEquals(Intake.AUTO_ADDED, repo.intake(shop, SpendSource.PUSH, text))
        assertTrue(inbox().isEmpty())
        val e = expenses().single()
        assertEquals(ExpenseSource.BANK, e.source)
        assertEquals(LocalDate.of(2026, 11, 16), e.date)
        assertEquals(Category.GROCERIES, e.category)
        // The same purchase told again by SMS is not added twice.
        assertEquals(Intake.DUPLICATE, repo.intake(shop.copy(time = t.plusMinutes(1)), SpendSource.SMS, text))
        // A transfer is never added without asking.
        assertEquals(Intake.INBOX, repo.intake(shop.copy(amount = 500.0, transfer = true), SpendSource.PUSH, "Перевод"))
    }

    @Test fun alreadyEnteredIsFlagged() = runBlocking {
        knowShop()
        repo.setAutoMerchant(merchantKey(shop.merchant), true)
        repo.addExpense(Expense(date = t.toLocalDate(), amount = 1250.0, currency = Currency.RUB, rates = null, title = "продукты", item = "продукты", category = Category.GROCERIES))
        assertEquals(Intake.INBOX, repo.intake(shop, SpendSource.PUSH, text))
        assertTrue(inbox().single().maybeDup)
        assertEquals(1, expenses().size)
    }

    @Test fun acceptMovesToLedgerAndLearns() = runBlocking {
        repo.intake(shop.copy(merchant = "KOFEMANIA"), SpendSource.PUSH, text)
        val card = inbox().single()
        repo.updateInboxGuess(card.id, "кофемания", Category.FOOD_OUT)
        repo.acceptInbox(card.id)
        repo.acceptInbox(card.id)
        val e = expenses().single()
        assertEquals(ExpenseSource.BANK, e.source)
        assertEquals("KOFEMANIA", e.title)
        assertEquals("кофемания", e.item)
        assertEquals(Category.FOOD_OUT, e.category)
        assertTrue(inbox().isEmpty())
        assertEquals(Category.FOOD_OUT, repo.dictionary.first().resolve("KOFEMANIA")?.category)
    }

    @Test fun acceptWithEditsKeepsTheEdits() = runBlocking {
        repo.intake(shop, SpendSource.PUSH, text)
        val card = inbox().single()
        val edited = Expense(date = LocalDate.of(2026, 11, 15), amount = 1200.0, currency = Currency.RUB, rates = null, title = "Пятёрочка", item = "пятёрочка", category = Category.GROCERIES)
        repo.acceptInbox(card.id, edited)
        val e = expenses().single()
        assertEquals(1200.0, e.amount, 0.001)
        assertEquals(LocalDate.of(2026, 11, 15), e.date)
        assertEquals(ExpenseSource.BANK, e.source)
    }

    @Test fun acceptAllSkipsUnparsed() = runBlocking {
        repo.intake(shop, SpendSource.PUSH, text)
        repo.intakeUnparsed(Bank.VTB, SpendSource.PUSH, "Списание по счёту на сумму сто рублей", t)
        repo.acceptAllInbox()
        assertEquals(1, expenses().size)
        val left = inbox().single()
        assertNull(left.amount)
        assertEquals("Списание по счёту на сумму сто рублей", left.text)
    }

    @Test fun twoPushesWithDifferentTextsAreTwoPurchases() = runBlocking {
        val fare = shop.copy(merchant = "METRO", amount = 62.0)
        assertEquals(Intake.INBOX, repo.intake(fare, SpendSource.PUSH, "Оплата 62р METRO Баланс: 1 000р"))
        assertEquals(Intake.INBOX, repo.intake(fare.copy(time = t.plusMinutes(1)), SpendSource.PUSH, "Оплата 62р METRO Баланс: 938р"))
        assertEquals(2, inbox().size)
    }

    @Test fun unparsedTwiceWithinThreeMinutesMakesOneCard() = runBlocking {
        assertTrue(repo.intakeUnparsed(Bank.VTB, SpendSource.PUSH, "Списание сто рублей", t) != null)
        assertNull(repo.intakeUnparsed(Bank.VTB, SpendSource.SMS, "VTB: списание 100", t.plusMinutes(1)))
        assertNull(repo.intakeUnparsed(Bank.VTB, SpendSource.PUSH, "Списание сто рублей", t.plusMinutes(2)))
        assertEquals(1, inbox().size)
        assertTrue(repo.intakeUnparsed(Bank.VTB, SpendSource.PUSH, "Другое списание", t.plusMinutes(2)) != null)
        assertTrue(repo.intakeUnparsed(Bank.VTB, SpendSource.SMS, "VTB: списание 100", t.plusMinutes(10)) != null)
        assertEquals(3, inbox().size)
    }

    @Test fun acceptAllLeavesLikelyDuplicates() = runBlocking {
        repo.addExpense(Expense(date = t.toLocalDate(), amount = 1250.0, currency = Currency.RUB, rates = null, title = "продукты", item = "продукты", category = Category.GROCERIES))
        repo.intake(shop, SpendSource.PUSH, text)
        repo.intake(shop.copy(merchant = "MAGNIT", amount = 99.0), SpendSource.PUSH, "y")
        repo.acceptAllInbox()
        assertEquals(2, expenses().size)
        assertTrue(inbox().single().maybeDup)
    }

    @Test fun autoMerchantWorksForAnUnknownShop() = runBlocking {
        repo.setAutoMerchant(merchantKey(shop.merchant), true)
        assertEquals(Intake.AUTO_ADDED, repo.intake(shop, SpendSource.PUSH, text))
        val e = expenses().single()
        assertEquals(Category.NONE, e.category)
        assertFalse(e.resolved)
    }

    @Test fun dismissDropsTheCard() = runBlocking {
        repo.intake(shop, SpendSource.PUSH, text)
        repo.dismissInbox(inbox().single().id)
        assertTrue(inbox().isEmpty())
        assertTrue(expenses().isEmpty())
    }
}
