package app.topor.core.bank

import app.topor.core.domain.Currency
import java.time.LocalDateTime

/** A card or account spend read from a bank's message. [merchant] is as the bank wrote it. */
data class BankSpend(
    val amount: Double,
    val currency: Currency,
    val merchant: String,
    val card: String?,
    val time: LocalDateTime,
    val bank: Bank,
    val transfer: Boolean,
)

sealed interface BankParse {
    data class Spend(val spend: BankSpend) : BankParse
    /** Income, refund, a code, an ad: nothing to record. */
    data object NotSpend : BankParse
    /** Says money went out, but the amount or currency could not be read. */
    data object Unknown : BankParse
}

/** Word starts that mean money went out. */
private val SPEND_WORDS = Regex("""(?iu)(?<![\p{L}])(покупк|оплат|списан|перевод)""")

/** Word starts that mean this is not a spend, when they come before any spend word. */
private val STOP_WORDS =
    Regex("""(?iu)(?<![\p{L}])(поступлени|зачислени|возврат|отмен|отказ|код|пароль|кешбэк|кэшбэк|пополнени)""")

private const val SEP = "   "

/** Amount with an optional sign and a currency right after it. */
private val AMOUNT = Regex(
    """([+-]?)(\d{1,3}(?:[$SEP]\d{3})+|\d+)(?:[.,](\d{1,2}))?[$SEP]?(₽|руб\.?|р\.?(?![\p{L}])|RUB|USD|\$|THB|฿|[A-Z]{3}(?![A-Za-z]))""",
)

private val CARD = Regex("""(?iu)(?:\*|VISA|MIR|МИР|MC|ECMC|MAES)[\s-]?(\d{4})(?!\d)""")

/** Where the merchant's name ends. */
private val MERCHANT_END = Regex("""(?iu)(баланс|доступно|остаток|,?\s*карта)""")

/** "1 250,50" → 1250.5. */
fun parseRubAmount(s: String): Double? =
    s.filterNot { it in SEP }.replace(',', '.').toDoubleOrNull()

private fun currencyOf(token: String): Currency? = when {
    token == "₽" || token.startsWith("р") || token.startsWith("руб") || token == "RUB" -> Currency.RUB
    token == "USD" || token == "$" -> Currency.USD
    token == "THB" || token == "฿" -> Currency.THB
    else -> null
}

fun parseBankMessage(bank: Bank, text: String, time: LocalDateTime): BankParse {
    val line = text.replace(Regex("""[\s  ]+"""), " ").trim()
    val spendWord = SPEND_WORDS.find(line) ?: return BankParse.NotSpend
    val stop = STOP_WORDS.find(line)
    if (stop != null && stop.range.first < spendWord.range.first) return BankParse.NotSpend
    val transfer = spendWord.value.lowercase().startsWith("перевод")
    if (transfer && Regex("""(?iu)^перевод\s+(от|из)\b""").containsMatchIn(line.substring(spendWord.range.first))) {
        return BankParse.NotSpend
    }

    val amount = AMOUNT.find(line, spendWord.range.last + 1) ?: return BankParse.Unknown
    if (amount.groupValues[1] == "+") return BankParse.NotSpend
    val currency = currencyOf(amount.groupValues[4]) ?: return BankParse.Unknown
    val number = amount.groupValues[2] + amount.groupValues[3].let { if (it.isEmpty()) "" else ".$it" }
    val value = parseRubAmount(number)?.takeIf { it > 0 } ?: return BankParse.Unknown

    val card = CARD.find(line)?.groupValues?.get(1)
    return BankParse.Spend(BankSpend(value, currency, merchantAfter(line, amount.range.last + 1), card, time, bank, transfer))
}

private fun merchantAfter(line: String, from: Int): String {
    var rest = line.substring(from).trimStart(' ', '.', ',', ':', ';', '-')
    rest = rest.replace(Regex("""(?iu)^(в|на)\s+"""), "")
    MERCHANT_END.find(rest)?.let { rest = rest.substring(0, it.range.first) }
    return rest.trim().trimEnd('.', ',', ';', ':').trim()
}
