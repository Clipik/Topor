package app.topor.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RecurringTest {
    private val rent = Recurring(
        title = "Аренда", amount = 12_000.0, currency = Currency.THB, category = Category.HOUSING,
        period = Period.MONTH, start = LocalDate.of(2026, 1, 31),
    )

    @Test fun monthlyKeepsTheDayAfterShortMonths() {
        assertEquals(LocalDate.of(2026, 2, 28), rent.occurrence(1))
        assertEquals(LocalDate.of(2026, 3, 31), rent.occurrence(2))
    }

    @Test fun dueListsOnlyUnpostedPaymentsUpToToday() {
        assertEquals(emptyList<LocalDate>(), rent.due(LocalDate.of(2026, 1, 30)))
        assertEquals(listOf(LocalDate.of(2026, 1, 31)), rent.due(LocalDate.of(2026, 1, 31)))
        val posted = rent.copy(posted = 1)
        assertEquals(listOf(LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 31)), posted.due(LocalDate.of(2026, 4, 1)))
        assertEquals(LocalDate.of(2026, 2, 28), posted.next)
    }

    @Test fun catchUpIsCapped() {
        val weekly = rent.copy(period = Period.WEEK, start = LocalDate.of(2000, 1, 1))
        assertEquals(MAX_RECURRING_CATCH_UP, weekly.due(LocalDate.of(2026, 1, 1)).size)
    }

    @Test fun expenseSpreadsMonthlyAndYearlyOverTheirPeriod() {
        val r = Rates(100.0, 35.0)
        val e = rent.expenseOn(LocalDate.of(2026, 1, 31), r)
        assertEquals(1, e.lifeMonths)
        assertEquals("аренда", e.item)
        assertEquals(r, e.rates)
        assertTrue(e.resolved)
        assertEquals(12, rent.copy(period = Period.YEAR).lifeMonths)
        assertNull(rent.copy(period = Period.WEEK).lifeMonths)
    }

    @Test fun perMonthConvertsAndScales() {
        val r = Rates(100.0, 35.0)
        assertEquals(12_000.0, rent.perMonth(Currency.THB, r)!!, 1e-9)
        assertEquals(1_000.0, rent.copy(period = Period.YEAR).perMonth(Currency.THB, r)!!, 1e-9)
        assertEquals(52.0 / 12 * 12_000, rent.copy(period = Period.WEEK).perMonth(Currency.THB, r)!!, 1e-6)
        assertNull(rent.perMonth(Currency.USD, null))
    }
}
