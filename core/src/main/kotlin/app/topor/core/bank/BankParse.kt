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

/** Not a spend when one of these comes before any spend word ("Оплата … пополнение" stays a spend). */
private val STOP_BEFORE = Regex("""(?iu)(?<![\p{L}])(поступлени|зачислени|кешбэк|кэшбэк|пополнени)""")

/** Anywhere in the text these mean nothing went out: cancelled, declined, a code, money coming in, or moved between own accounts. */
private val STOP_ANYWHERE = Regex(
    """(?iu)(?<![\p{L}])(отмен|отклон|отказ|возврат|пароль|подтверд|не\s+выполн|входящ|вам\s+перевод|между\s+своими|код(?![\p{L}]))""" +
        """|(?<![\p{L}])перевод(?:\s+\S+){0,6}?\s+от\s""" +
        """|(?<![\p{L}])на\s+(вклад|накопит|свой)""" +
        // Shop and ad pushes (the Ozon app tells both orders and bank spends).
        """|(?<![\p{L}])(оплатите|заказ|скидк|промокод)""",
)

/**
 * Amount with an optional sign and a currency right after it, in a line whose spaces are all plain ones.
 * Nothing number-like may stand right before it, so a date, a time or card digits are not read as its thousands.
 */
private val AMOUNT = Regex(
    """(?<![\d.,:*])([+-]?)(\d{1,3}(?: \d{3})+|\d+)(?:[.,](\d{1,2}))? ?""" +
        """((?iu:₽|руб\.?|р\.?(?![\p{L}])|RUB|RUR|USD|THB)|\$|฿|[A-Z]{3}(?![A-Za-z]))""",
)

private val CARD = Regex("""(?iu)(?:\*|VISA|MIR|МИР|MC|ECMC|MAES)[\s-]?(\d{4})(?!\d)""")

/** Where the merchant's name ends. */
private val MERCHANT_END = Regex("""(?iu)(баланс|доступно|остаток|,?\s*карта)""")

/** Any whitespace, the thin and non-breaking spaces banks put inside amounts included. */
private val SPACES = Regex("""[\s\p{Zs}]+""")

/** "1 250,50" → 1250.5, whatever kind of space separates the thousands. */
fun parseRubAmount(s: String): Double? = s.replace(SPACES, "").replace(',', '.').toDoubleOrNull()

private fun currencyOf(token: String): Currency? = when (val t = token.lowercase()) {
    "₽", "rub", "rur" -> Currency.RUB
    "usd", "$" -> Currency.USD
    "thb", "฿" -> Currency.THB
    else -> if (t.startsWith("р")) Currency.RUB else null
}

fun parseBankMessage(bank: Bank, text: String, time: LocalDateTime): BankParse {
    val line = text.replace(SPACES, " ").trim()
    val spendWord = SPEND_WORDS.find(line) ?: return BankParse.NotSpend
    val stop = STOP_BEFORE.find(line)
    if (stop != null && stop.range.first < spendWord.range.first) return BankParse.NotSpend
    if (STOP_ANYWHERE.containsMatchIn(line)) return BankParse.NotSpend
    val transfer = spendWord.value.lowercase().startsWith("перевод")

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
