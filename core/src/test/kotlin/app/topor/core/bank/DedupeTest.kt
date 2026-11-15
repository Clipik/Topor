package app.topor.core.bank

import app.topor.core.domain.Category
import app.topor.core.domain.Currency
import app.topor.core.domain.Expense
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class DedupeTest {
    private val t = LocalDateTime.of(2026, 11, 16, 14, 2, 0)
    private val a = BankSpend(1250.0, Currency.RUB, "PYATEROCHKA", "1234", t, Bank.SBER, transfer = false)

    @Test fun sameWithinThreeMinutes() {
        assertTrue(sameSpend(a, a.copy(time = t.plusMinutes(2).plusSeconds(59))))
        assertTrue(sameSpend(a, a.copy(time = t.minusMinutes(3))))
        assertFalse(sameSpend(a, a.copy(time = t.plusMinutes(3).plusSeconds(1))))
    }

    @Test fun differentAmountOrCardIsDifferent() {
        assertFalse(sameSpend(a, a.copy(amount = 1250.01)))
        assertFalse(sameSpend(a, a.copy(card = "5678")))
        assertFalse(sameSpend(a, a.copy(currency = Currency.USD)))
    }

    @Test fun withoutCardTheBankDecides() {
        assertTrue(sameSpend(a, a.copy(card = null)))
        assertFalse(sameSpend(a.copy(card = null), a.copy(bank = Bank.TBANK)))
    }

    private fun expense(date: LocalDate, amount: Double, c: Currency = Currency.RUB) =
        Expense(date = date, amount = amount, currency = c, rates = null, title = "x", item = "x", category = Category.OTHER)

    @Test fun looksEnteredMatchesDayCurrencyAndAmount() {
        assertTrue(looksEntered(a, listOf(expense(LocalDate.of(2026, 11, 16), 1250.0))))
        assertFalse(looksEntered(a, listOf(expense(LocalDate.of(2026, 11, 15), 1250.0))))
        assertFalse(looksEntered(a, listOf(expense(LocalDate.of(2026, 11, 16), 1250.0, Currency.USD))))
        assertFalse(looksEntered(a, listOf(expense(LocalDate.of(2026, 11, 16), 1200.0))))
    }

    @Test fun merchantKeyIgnoresTerminalNumbers() {
        assertEquals(merchantKey("PYATEROCHKA 6123"), merchantKey("Pyaterochka 0412"))
        assertEquals("pyaterochka", merchantKey("PYATEROCHKA 6123"))
        assertNotEquals(merchantKey("MAGNIT"), merchantKey("PYATEROCHKA"))
        assertEquals("900", merchantKey("900"))
    }
}
