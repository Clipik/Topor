package app.topor.core.domain

import app.topor.core.domain.Category.Companion.GROCERIES
import app.topor.core.domain.Category.Companion.NONE
import app.topor.core.domain.Category.Companion.OTHER
import app.topor.core.domain.Category.Companion.TRANSPORT
import app.topor.core.domain.Currency.RUB
import app.topor.core.domain.Currency.THB
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SuggestTest {
    private fun d(n: Int): LocalDate = LocalDate.of(2026, 1, 1).plusDays(n.toLong())
    private fun e(id: Long, day: Int, amount: Double, title: String, item: String = title, cur: Currency = THB) =
        Expense(id = id, date = d(day), amount = amount, currency = cur, rates = null, title = title, item = item, category = TRANSPORT)

    @Test fun suggestsMostFrequentItemForTheAmount() {
        val list = listOf(e(1, 0, 15.0, "сонгтео", "туктук"), e(2, 1, 15.0, "сонгтео", "туктук"), e(3, 2, 15.0, "вода"))
        assertEquals("сонгтео", suggestForAmount(list, 15.0, THB))
    }

    @Test fun noSuggestionForASingleOccurrence() {
        assertNull(suggestForAmount(listOf(e(1, 0, 15.0, "сонгтео")), 15.0, THB))
    }

    @Test fun noSuggestionAcrossCurrenciesOrAmounts() {
        val list = listOf(e(1, 0, 15.0, "сонгтео"), e(2, 1, 15.0, "сонгтео"))
        assertNull(suggestForAmount(list, 15.0, RUB))
        assertNull(suggestForAmount(list, 16.0, THB))
    }

    @Test fun tieGoesToTheMostRecent() {
        val list = listOf(
            e(1, 0, 40.0, "вода"), e(2, 1, 40.0, "вода"),
            e(3, 2, 40.0, "кофе"), e(4, 3, 40.0, "кофе"),
        )
        assertEquals("кофе", suggestForAmount(list, 40.0, THB))
    }

    @Test fun suggestionUsesLatestTitleOfTheItem() {
        val list = listOf(e(1, 0, 15.0, "тук-тук", "туктук"), e(2, 1, 15.0, "сонгтео", "туктук"))
        assertEquals("сонгтео", suggestForAmount(list, 15.0, THB))
    }

    @Test fun recentIsUniqueNewestFirstAndSkipsReceipts() {
        val receipt = e(9, 9, 500.0, "Big C").copy(subItems = listOf(SubItem("свёкла", 1.0, 40.0)))
        val list = listOf(e(1, 0, 15.0, "сонгтео", "туктук"), e(2, 5, 15.0, "сонгтео", "туктук"), e(3, 3, 60.0, "кофе"), receipt)
        val r = recent(list)
        assertEquals(listOf(2L, 3L), r.map { it.id })
    }

    @Test fun recentRespectsLimit() {
        val list = (1..30).map { e(it.toLong(), it, it.toDouble(), "t$it") }
        assertEquals(20, recent(list).size)
        assertEquals(30L, recent(list).first().id)
    }

    @Test fun frequentOrdersByCountThenRecency() {
        val list = listOf(
            e(1, 0, 60.0, "кофе"), e(2, 1, 60.0, "кофе"), e(3, 2, 60.0, "кофе"),
            e(4, 3, 15.0, "сонгтео", "туктук"), e(5, 4, 15.0, "сонгтео", "туктук"),
            e(6, 8, 40.0, "вода"), e(7, 9, 40.0, "вода"),
        )
        assertEquals(listOf("кофе", "вода", "сонгтео"), frequent(list).map { it.title })
        assertEquals(listOf("кофе"), frequent(list, limit = 1).map { it.title })
    }

    @Test fun receiptTotalWithinOnePercentIsFine() {
        val rc = Receipt("7-Eleven", GROCERIES, null, THB, 100.0, listOf(SubItem("a", 1.0, 60.0), SubItem("b", 2.0, 40.5)))
        assertFalse(rc.totalMismatch())
    }

    @Test fun receiptTotalMismatchIsFlagged() {
        assertTrue(Receipt("7-Eleven", GROCERIES, null, THB, 100.0, listOf(SubItem("a", 1.0, 60.0))).totalMismatch())
    }

    @Test fun receiptWithoutItemsHasNothingToCompare() {
        assertFalse(Receipt("x", NONE, null, null, 100.0, emptyList()).totalMismatch())
        assertFalse(Receipt("x", OTHER, null, null, 100.0, emptyList()).totalMismatch())
    }
}
