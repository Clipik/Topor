package app.topor.core.domain

import kotlinx.serialization.Serializable
import java.time.LocalDate

@Serializable
enum class Period(val title: String) {
    WEEK("каждую неделю"),
    MONTH("каждый месяц"),
    YEAR("каждый год"),
}

/** Most payments written down in one pass; any rest follows on the next pass. */
const val MAX_RECURRING_CATCH_UP = 120

/**
 * A payment that comes back on its own: rent, subscriptions, phone.
 * Payment number n falls on [start] plus n periods; [posted] payments have already become expenses.
 */
@Serializable
data class Recurring(
    val id: Long = 0,
    val title: String,
    val amount: Double,
    val currency: Currency,
    val category: Category,
    val period: Period,
    @Serializable(with = LocalDateSerializer::class) val start: LocalDate,
    val posted: Int = 0,
) {
    /** Counted from [start] each time, so the 31st stays the 31st after a short month. */
    fun occurrence(n: Int): LocalDate = when (period) {
        Period.WEEK -> start.plusWeeks(n.toLong())
        Period.MONTH -> start.plusMonths(n.toLong())
        Period.YEAR -> start.plusYears(n.toLong())
    }

    val next: LocalDate get() = occurrence(posted)

    /** Payments due by [today] that are not expenses yet. */
    fun due(today: LocalDate): List<LocalDate> {
        val out = ArrayList<LocalDate>()
        var n = posted
        while (out.size < MAX_RECURRING_CATCH_UP) {
            val d = occurrence(n)
            if (d > today) break
            out += d
            n++
        }
        return out
    }

    /**
     * A monthly or yearly payment covers the whole period, so the chart spreads it over that period
     * the way it spreads a durable purchase over its life. Weekly ones are short enough to count on the day.
     */
    val lifeMonths: Int?
        get() = when (period) {
            Period.WEEK -> null
            Period.MONTH -> 1
            Period.YEAR -> 12
        }

    fun expenseOn(day: LocalDate, rates: Rates?) = Expense(
        date = day,
        amount = amount,
        currency = currency,
        rates = rates,
        title = title,
        item = normalize(title),
        category = category,
        lifeMonths = lifeMonths,
    )

    /** Rough cost of one month, for the total at the top of the list. */
    fun perMonth(c: Currency, rates: Rates?): Double? = convert(amount, currency, c, rates)?.let {
        when (period) {
            Period.WEEK -> it * 52 / 12
            Period.MONTH -> it
            Period.YEAR -> it / 12
        }
    }
}
