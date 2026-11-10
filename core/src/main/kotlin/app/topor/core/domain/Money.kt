package app.topor.core.domain

import kotlinx.serialization.Serializable

@Serializable
enum class Currency(val sign: String) { RUB("₽"), USD("$"), THB("฿") }

/** Manual exchange rates: how much one US dollar costs in roubles and in baht. */
@Serializable
data class Rates(val usdRub: Double, val usdThb: Double) {
    val valid: Boolean
        get() = usdRub.isFinite() && usdThb.isFinite() && usdRub > 0 && usdThb > 0

    internal fun perUsd(c: Currency): Double = when (c) {
        Currency.USD -> 1.0
        Currency.RUB -> usdRub
        Currency.THB -> usdThb
    }
}

/** Converts through USD. Returns null when a conversion is needed but the rates are missing or unusable. */
fun convert(amount: Double, from: Currency, to: Currency, rates: Rates?): Double? {
    if (from == to) return amount
    if (rates == null || !rates.valid) return null
    return amount / rates.perUsd(from) * rates.perUsd(to)
}

private val amountPattern = Regex("""\d+([.,]\d*)?|[.,]\d+""")

/** Parses what a person types into the amount field. Comma equals dot; zero and garbage give null. */
fun parseAmount(text: String): Double? {
    val t = text.filterNot { it.isWhitespace() }
    if (!amountPattern.matches(t)) return null
    val v = t.replace(',', '.').toDoubleOrNull() ?: return null
    return if (v.isFinite() && v > 0 && v < 1e12) v else null
}
