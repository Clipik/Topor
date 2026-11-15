package app.topor.core.bank

import app.topor.core.domain.Expense
import app.topor.core.domain.normalize
import java.time.Duration
import kotlin.math.abs

/** How far apart a push and an SMS about one purchase may arrive. */
private val SAME_SPEND_WINDOW: Duration = Duration.ofMinutes(3)

private const val CENT = 0.005

/** The same purchase told twice: same amount and card (or bank, when a card is missing) within three minutes. */
fun sameSpend(a: BankSpend, b: BankSpend): Boolean {
    if (a.currency != b.currency || abs(a.amount - b.amount) > CENT) return false
    val sameOrigin = if (a.card != null && b.card != null) a.card == b.card else a.bank == b.bank
    return sameOrigin && abs(Duration.between(a.time, b.time).seconds) <= SAME_SPEND_WINDOW.seconds
}

/** Something with the same day, currency and amount is already in the ledger, probably typed by hand. */
fun looksEntered(s: BankSpend, expenses: List<Expense>): Boolean {
    val day = s.time.toLocalDate()
    return expenses.any { it.date == day && it.currency == s.currency && abs(it.amount - s.amount) <= CENT }
}

/** One key per shop, whatever terminal number the bank appends: "PYATEROCHKA 6123" → "pyaterochka". */
fun merchantKey(merchant: String): String {
    val trimmed = merchant.trim().replace(Regex("""(\s+\d+)+$"""), "")
    return normalize(trimmed.ifEmpty { merchant })
}
