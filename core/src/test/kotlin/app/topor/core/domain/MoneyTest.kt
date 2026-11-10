package app.topor.core.domain

import app.topor.core.domain.Currency.RUB
import app.topor.core.domain.Currency.THB
import app.topor.core.domain.Currency.USD
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyTest {
    private val r = Rates(usdRub = 100.0, usdThb = 35.0)

    @Test fun convertsThroughUsd() {
        assertEquals(35.0, convert(1.0, USD, THB, r)!!, 1e-9)
        assertEquals(2.857142857, convert(100.0, THB, USD, r)!!, 1e-6)
        assertEquals(1000.0, convert(350.0, THB, RUB, r)!!, 1e-9)
    }

    @Test fun sameCurrencyNeedsNoRates() {
        assertEquals(15.0, convert(15.0, THB, THB, null)!!, 1e-9)
    }

    @Test fun missingOrZeroRatesGiveNull() {
        assertNull(convert(15.0, THB, RUB, null))
        assertNull(convert(15.0, THB, RUB, Rates(0.0, 35.0)))
        assertNull(convert(15.0, THB, RUB, Rates(100.0, Double.NaN)))
    }

    @Test fun ratesValidity() {
        assertTrue(r.valid)
        assertFalse(Rates(0.0, 35.0).valid)
        assertFalse(Rates(100.0, -1.0).valid)
        assertFalse(Rates(Double.POSITIVE_INFINITY, 35.0).valid)
    }

    @Test fun parsesAmountsAsTyped() {
        assertEquals(12.5, parseAmount("12,50")!!, 1e-9)
        assertEquals(12.5, parseAmount("12.50")!!, 1e-9)
        assertEquals(12.0, parseAmount("012")!!, 1e-9)
        assertEquals(1500.0, parseAmount("1 500")!!, 1e-9)
    }

    @Test fun rejectsZeroAndGarbageAmounts() {
        for (bad in listOf("", " ", "0", "0,00", ".", ",", "-5", "1.2.3", "abc", "1e400", "1e5", "NaN", "Infinity", "9999999999999")) {
            assertNull("should reject '$bad'", parseAmount(bad))
        }
    }

    @Test fun categoryByNameOrTitle() {
        assertEquals(Category.TRANSPORT, categoryOf("транспорт"))
        assertEquals(Category.TRANSPORT, categoryOf("TRANSPORT"))
        assertEquals(Category.FOOD_OUT, categoryOf(" Еда вне дома "))
        assertEquals(Category.NONE, categoryOf("крипта"))
        assertEquals(Category.NONE, categoryOf(null))
    }

    @Test fun categoryListMatchesSpec() {
        assertEquals(
            listOf("еда вне дома", "продукты", "транспорт", "жильё", "связь", "здоровье", "развлечения", "одежда", "техника", "прочее", "без категории"),
            Category.entries.map { it.title },
        )
    }
}
