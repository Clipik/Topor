package app.topor.data

import app.topor.core.bank.Bank
import app.topor.core.bank.BankSpend
import app.topor.core.bank.SpendSource
import app.topor.core.domain.Category
import app.topor.core.domain.Currency
import app.topor.core.domain.categoryByKey
import java.time.LocalDateTime

/** A bank spend waiting in the inbox. [amount] is null when the message could not be read; [text] then says what came. */
data class InboxItem(
    val id: Long,
    val source: SpendSource,
    val bank: Bank,
    val text: String,
    val time: LocalDateTime,
    val amount: Double?,
    val currency: Currency,
    val merchant: String,
    val card: String?,
    val transfer: Boolean,
    val item: String,
    val category: Category,
    val resolved: Boolean,
    val maybeDup: Boolean,
) {
    /** The spend it stands for, when the message was read. */
    val spend: BankSpend? get() = amount?.let { BankSpend(it, currency, merchant, card, time, bank, transfer) }
}

/** What became of a bank message. */
enum class Intake { INBOX, AUTO_ADDED, DUPLICATE }

internal fun InboxRow.toDomain(cats: List<Category>) = InboxItem(
    id = id,
    source = SpendSource.entries.firstOrNull { it.name == source } ?: SpendSource.PUSH,
    bank = Bank.entries.firstOrNull { it.name == bank } ?: Bank.SBER,
    text = text,
    time = runCatching { LocalDateTime.parse(time) }.getOrElse { LocalDateTime.now() },
    amount = amount,
    currency = Currency.entries.firstOrNull { it.name == currency } ?: Currency.RUB,
    merchant = merchant,
    card = card,
    transfer = transfer,
    item = item,
    category = categoryByKey(category, cats),
    resolved = resolved,
    maybeDup = maybeDup,
)
