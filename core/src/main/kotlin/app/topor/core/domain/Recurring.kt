package app.topor.core.domain

import kotlinx.serialization.Serializable
import java.time.LocalDate

enum class PeriodUnit { DAY, WEEK, MONTH }

/**
 * How often a payment comes back, from every day to every year: the stops of the slider, in order.
 * WEEK, MONTH and YEAR keep their old names, so earlier data and backups still read.
 */
@Serializable
enum class Period(val title: String, val short: String, val unit: PeriodUnit, val count: Int) {
    DAY("каждый день", "день", PeriodUnit.DAY, 1),
    TWO_DAYS("каждые 2 дня", "2 дня", PeriodUnit.DAY, 2),
    THREE_DAYS("каждые 3 дня", "3 дня", PeriodUnit.DAY, 3),
    WEEK("каждую неделю", "неделя", PeriodUnit.WEEK, 1),
    TWO_WEEKS("каждые 2 недели", "2 недели", PeriodUnit.WEEK, 2),
    MONTH("каждый месяц", "месяц", PeriodUnit.MONTH, 1),
    TWO_MONTHS("каждые 2 месяца", "2 месяца", PeriodUnit.MONTH, 2),
    QUARTER("каждые 3 месяца", "3 месяца", PeriodUnit.MONTH, 3),
    HALF_YEAR("каждые полгода", "полгода", PeriodUnit.MONTH, 6),
    YEAR("каждый год", "год", PeriodUnit.MONTH, 12),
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
    fun occurrence(n: Int): LocalDate {
        val steps = n.toLong() * period.count
        return when (period.unit) {
            PeriodUnit.DAY -> start.plusDays(steps)
            PeriodUnit.WEEK -> start.plusWeeks(steps)
            PeriodUnit.MONTH -> start.plusMonths(steps)
        }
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
     * the way it spreads a durable purchase over its life. Shorter ones are counted on the day.
     */
    val lifeMonths: Int?
        get() = if (period.unit == PeriodUnit.MONTH) period.count else null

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
        when (period.unit) {
            PeriodUnit.DAY -> it * 365 / 12 / period.count
            PeriodUnit.WEEK -> it * 52 / 12 / period.count
            PeriodUnit.MONTH -> it / period.count
        }
    }
}
