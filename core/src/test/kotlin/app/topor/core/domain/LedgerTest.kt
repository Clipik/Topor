package app.topor.core.domain

import app.topor.core.domain.Category.Companion.TECH
import app.topor.core.domain.Category.Companion.TRANSPORT
import app.topor.core.domain.Currency.RUB
import app.topor.core.domain.Currency.THB
import app.topor.core.domain.Currency.USD
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class LedgerTest {
    private val r = Rates(usdRub = 100.0, usdThb = 35.0)
    private fun d(n: Int): LocalDate = LocalDate.of(2026, 1, 1).plusDays(n.toLong())

    private val laptop = Expense(
        date = d(0), amount = 1826.0, currency = USD, rates = r,
        title = "ноутбук", item = "ноутбук", category = TECH, lifeMonths = 60,
    )
    private val ride = Expense(
        date = d(3), amount = 15.0, currency = THB, rates = r,
        title = "сонгтео", item = "туктук", category = TRANSPORT,
    )
    private val top = TopUp(date = d(0), amount = 3000.0, currency = USD, rates = r)

    @Test fun lifeDaysFromMonths() {
        assertEquals(1826, lifeDays(60))
        assertEquals(1, lifeDays(null))
        assertEquals(1, lifeDays(0))
        assertEquals(1, lifeDays(-3))
    }

    @Test fun durablePurchaseIsSpreadOverItsLife() {
        assertEquals(1.0, dailyShare(laptop, d(0), USD), 1e-6)
        assertEquals(1.0, dailyShare(laptop, d(1825), USD), 1e-6)
        assertEquals(0.0, dailyShare(laptop, d(1826), USD), 1e-9)
        assertEquals(0.0, dailyShare(laptop, d(-1), USD), 1e-9)
    }

    @Test fun ordinaryExpenseLandsOnItsDay() {
        assertEquals(15.0, dailyShare(ride, d(3), THB), 1e-9)
        assertEquals(0.0, dailyShare(ride, d(4), THB), 1e-9)
    }

    @Test fun conversionUsesTheExpenseSnapshot() {
        assertEquals(15.0 / 35.0 * 100.0, ride.amountIn(RUB), 1e-9)
        assertEquals(15.0, ride.copy(rates = null).amountIn(THB), 1e-9)
        assertEquals(0.0, ride.copy(rates = null).amountIn(RUB), 1e-9)
    }

    @Test fun seriesCoversEveryDayIncludingEmptyOnes() {
        val s = dailySeries(listOf(ride), d(0), d(6), THB)
        assertEquals(7, s.size)
        assertEquals(d(0), s.first().first)
        assertEquals(0.0, s[0].second, 1e-9)
        assertEquals(15.0, s[3].second, 1e-9)
        assertTrue(dailySeries(listOf(ride), d(6), d(0), THB).isEmpty())
    }

    @Test fun categoryTotalsUseAmortizedShares() {
        val m = byCategory(listOf(laptop, ride), d(0), d(9), USD)
        assertEquals(10.0, m[TECH]!!, 1e-6)
        assertEquals(15.0 / 35.0, m[TRANSPORT]!!, 1e-9)
        assertEquals(2, m.size)
    }

    @Test fun balanceTakesFullPriceAtOnce() {
        assertEquals(3000.0 - 1826.0 - 15.0 / 35.0, balance(listOf(top), listOf(laptop, ride), USD)!!, 1e-6)
    }

    @Test fun balanceIgnoresExpensesBeforeFirstTopUp() {
        assertEquals(3000.0, balance(listOf(top), listOf(ride.copy(date = d(-5))), USD)!!, 1e-9)
    }

    @Test fun balanceWithoutTopUpsIsUnknown() {
        assertNull(balance(emptyList(), listOf(ride), USD))
    }

    @Test fun forecastNeedsABudget() {
        assertEquals(Forecast.NoBudget, forecast(emptyList(), listOf(ride), d(10), THB))
    }

    @Test fun forecastNeedsAWeekOfData() {
        assertEquals(Forecast.NotEnoughData, forecast(listOf(top), listOf(ride), d(5), THB))
    }

    @Test fun forecastWithNoSpendingIsNotInfinite() {
        assertEquals(Forecast.NotEnoughData, forecast(listOf(top), emptyList(), d(40), THB))
        // spending long ago, nothing inside the 30-day window
        assertEquals(Forecast.NotEnoughData, forecast(listOf(top), listOf(ride), d(200), THB))
    }

    @Test fun forecastDividesBalanceByDailyPace() {
        val daily = (0..9).map { ride.copy(date = d(it), amount = 350.0) } // 10 USD a day
        val f = forecast(listOf(top), daily, d(9), USD) as Forecast.Lasts
        assertEquals(10.0, f.perDay, 1e-6)
        assertEquals(2900.0, f.balance, 1e-6)
        assertEquals(290, f.days)
        assertEquals(d(9 + 290), f.until)
    }

    @Test fun forecastWithSpentBudgetIsZeroDays() {
        val daily = (0..9).map { ride.copy(date = d(it), amount = 350.0) }
        val broke = forecast(listOf(top.copy(amount = 50.0)), daily, d(9), USD) as Forecast.Lasts
        assertEquals(0, broke.days)
        assertEquals(d(9), broke.until)
    }

    @Test fun paceWindowIsCappedAtThirtyDays() {
        // 60 days of 10 USD a day, then a 30-day window still averages 10
        val daily = (0..59).map { ride.copy(date = d(it), amount = 350.0) }
        val f = forecast(listOf(top), daily, d(59), USD) as Forecast.Lasts
        assertEquals(10.0, f.perDay, 1e-6)
    }
}
