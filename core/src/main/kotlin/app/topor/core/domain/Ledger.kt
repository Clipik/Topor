package app.topor.core.domain

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.floor
import kotlin.math.roundToInt

object LocalDateSerializer : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDate", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}

/** A receipt line. [price] is the total for the line, not the unit price. */
@Serializable
data class SubItem(val name: String, val qty: Double, val price: Double)

/**
 * One expense. [rates] is the snapshot taken when it was entered, so later rate updates
 * never rewrite history. [lifeMonths] set means the purchase is amortized over its service life.
 */
@Serializable
data class Expense(
    val id: Long = 0,
    @Serializable(with = LocalDateSerializer::class) val date: LocalDate,
    val amount: Double,
    val currency: Currency,
    val rates: Rates?,
    val title: String,
    val item: String,
    val category: Category,
    val lifeMonths: Int? = null,
    val resolved: Boolean = true,
    val subItems: List<SubItem> = emptyList(),
    /** A service life proposed after the fact (offline entry resolved later); applied only when the user agrees. */
    val suggestedLife: Int? = null,
    /** Typed in, caught from a bank message, or carried over from another app. */
    val source: ExpenseSource = ExpenseSource.MANUAL,
)

enum class ExpenseSource { MANUAL, BANK, IMPORT }

@Serializable
data class TopUp(
    val id: Long = 0,
    @Serializable(with = LocalDateSerializer::class) val date: LocalDate,
    val amount: Double,
    val currency: Currency,
    val rates: Rates?,
)

/** Amount in [c] by the expense's own rate snapshot; 0 when it cannot be converted. */
fun Expense.amountIn(c: Currency): Double = convert(amount, currency, c, rates) ?: 0.0

fun TopUp.amountIn(c: Currency): Double = convert(amount, currency, c, rates) ?: 0.0

const val DAYS_PER_MONTH = 30.44

/** Service life in days; anything without a positive life counts as a single day. */
fun lifeDays(lifeMonths: Int?): Int =
    if (lifeMonths == null || lifeMonths <= 0) 1 else maxOf(1, (lifeMonths * DAYS_PER_MONTH).roundToInt())

/** The part of an expense that falls on [day]: the whole amount, or an even slice of a durable purchase. */
fun dailyShare(e: Expense, day: LocalDate, c: Currency): Double {
    val life = lifeDays(e.lifeMonths)
    val offset = ChronoUnit.DAYS.between(e.date, day)
    return if (offset in 0 until life) e.amountIn(c) / life else 0.0
}

private fun shareBetween(e: Expense, from: LocalDate, to: LocalDate, c: Currency): Double {
    val life = lifeDays(e.lifeMonths)
    val start = maxOf(from, e.date)
    val end = minOf(to, e.date.plusDays(life - 1L))
    val days = ChronoUnit.DAYS.between(start, end) + 1
    return if (days > 0) e.amountIn(c) / life * days else 0.0
}

/** Amortized spending for every day in [from]..[to], days without spending included as zeros. */
fun dailySeries(expenses: List<Expense>, from: LocalDate, to: LocalDate, c: Currency): List<Pair<LocalDate, Double>> {
    if (to < from) return emptyList()
    val n = ChronoUnit.DAYS.between(from, to).toInt() + 1
    val totals = DoubleArray(n)
    for (e in expenses) {
        val life = lifeDays(e.lifeMonths)
        val share = e.amountIn(c) / life
        val first = maxOf(0L, ChronoUnit.DAYS.between(from, e.date))
        val last = minOf(n - 1L, ChronoUnit.DAYS.between(from, e.date) + life - 1)
        var i = first
        while (i <= last) { totals[i.toInt()] += share; i++ }
    }
    return List(n) { from.plusDays(it.toLong()) to totals[it] }
}

/** Amortized spending per category over [from]..[to]; categories with nothing spent are absent. */
fun byCategory(expenses: List<Expense>, from: LocalDate, to: LocalDate, c: Currency): Map<Category, Double> {
    val out = LinkedHashMap<Category, Double>()
    for (e in expenses) {
        val v = shareBetween(e, from, to, c)
        if (v > 0) out[e.category] = (out[e.category] ?: 0.0) + v
    }
    return out
}

/**
 * Money left: all top-ups minus the full price of every expense since the first top-up.
 * Null until a budget has been set.
 */
fun balance(topUps: List<TopUp>, expenses: List<Expense>, c: Currency): Double? {
    val start = topUps.minOfOrNull { it.date } ?: return null
    return topUps.sumOf { it.amountIn(c) } - expenses.filter { it.date >= start }.sumOf { it.amountIn(c) }
}

sealed interface Forecast {
    object NoBudget : Forecast
    object NotEnoughData : Forecast
    data class Lasts(val days: Int, val until: LocalDate, val balance: Double, val perDay: Double) : Forecast
}

const val PACE_WINDOW_DAYS = 30
const val MIN_DAYS_FOR_FORECAST = 7

/** How long the remaining budget lasts at the amortized pace of the last [PACE_WINDOW_DAYS] days. */
fun forecast(topUps: List<TopUp>, expenses: List<Expense>, today: LocalDate, c: Currency): Forecast {
    val left = balance(topUps, expenses, c) ?: return Forecast.NoBudget
    val first = expenses.minOfOrNull { it.date } ?: return Forecast.NotEnoughData
    val known = ChronoUnit.DAYS.between(first, today) + 1
    if (known < MIN_DAYS_FOR_FORECAST) return Forecast.NotEnoughData
    val window = minOf(PACE_WINDOW_DAYS.toLong(), known)
    val from = today.minusDays(window - 1)
    val perDay = expenses.sumOf { shareBetween(it, from, today, c) } / window
    if (!perDay.isFinite() || perDay <= 0) return Forecast.NotEnoughData
    val days = if (left <= 0) 0 else floor(left / perDay).coerceAtMost(36500.0).toInt()
    return Forecast.Lasts(days, today.plusDays(days.toLong()), left, perDay)
}
