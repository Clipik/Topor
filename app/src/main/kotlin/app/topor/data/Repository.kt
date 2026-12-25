package app.topor.data

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import app.topor.App
import app.topor.core.bank.Bank
import app.topor.core.bank.BankSpend
import app.topor.core.bank.SpendSource
import app.topor.core.bank.looksEntered
import app.topor.core.bank.merchantKey
import app.topor.core.bank.sameSpend
import app.topor.core.domain.Backup
import app.topor.core.domain.Category
import app.topor.core.domain.Currency
import app.topor.core.domain.DictEntry
import app.topor.core.domain.Dictionary
import app.topor.core.domain.Expense
import app.topor.core.domain.ExpenseSource
import app.topor.core.domain.Period
import app.topor.core.domain.Rates
import app.topor.core.domain.Receipt
import app.topor.core.domain.Recurring
import app.topor.core.domain.SEED
import app.topor.core.domain.SubItem
import app.topor.core.domain.TopUp
import app.topor.core.domain.balance
import app.topor.core.domain.categoryByKey
import app.topor.core.domain.normalize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.abs

/** A receipt photo not yet saved as an expense; [result] is what was read from it, once it has been. */
data class PendingReceipt(val id: Long, val path: String, val failed: Boolean, val result: Receipt? = null)

/** The only door between the screens and stored data. */
class Repository(private val context: Context, secrets: Secrets = KeystoreSecrets()) {
    private val db = Room.databaseBuilder(context, Db::class.java, "topor.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4).build()
    val settings = Settings(context, secrets)

    /** For writes that must finish even after the screen that started them is gone. */
    val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Two screens may ask to post due payments at once; each payment must be written only once. */
    private val posting = Mutex()

    /** The user's own categories; stored rows keep only the key, so every read looks the rest up here. */
    val customCategories: Flow<List<Category>> = settings.customCategories

    /** Built-in categories, then the user's own, as the pickers offer them. */
    val categories: Flow<List<Category>> = customCategories.map { Category.entries + it }

    suspend fun addCategory(c: Category) = settings.addCustomCategory(c)

    val expenses: Flow<List<Expense>> = combine(db.expenses().all(), customCategories) { rows, cats -> rows.map { it.toDomain(cats) } }
    val topUps: Flow<List<TopUp>> = db.topUps().all().map { rows -> rows.map { it.toDomain() } }

    /** Seed vocabulary plus everything learned; learned entries win. */
    val dictionary: Flow<Dictionary> =
        combine(db.aliases().all(), customCategories) { rows, cats -> Dictionary(SEED + rows.map { it.toDomain(cats) }) }

    val recurring: Flow<List<Recurring>> = combine(db.recurring().all(), customCategories) { rows, cats -> rows.map { it.toDomain(cats) } }

    suspend fun recurring(id: Long): Recurring? = db.recurring().byId(id)?.toDomain(customCategories.first())

    /** Saves a new or changed payment and writes down anything already due; returns its id. */
    suspend fun saveRecurring(r: Recurring): Long {
        val id = if (r.id == 0L) db.recurring().insert(r.toRow()) else r.id.also { db.recurring().update(r.toRow()) }
        postDueRecurring(LocalDate.now())
        return id
    }

    /** Starts a payment whose first expense the caller has already written; nothing else is due yet. */
    suspend fun startRecurring(r: Recurring): Long = db.recurring().insert(r.copy(id = 0).toRow())

    /** Expenses already written down for it stay in the history. */
    suspend fun deleteRecurring(id: Long) = db.recurring().delete(id)

    /** Turns every payment due by [today] into an expense, at today's rates. */
    suspend fun postDueRecurring(today: LocalDate) = posting.withLock {
        val rates = settings.rates.first()
        db.withTransaction {
            val cats = customCategories.first()
            for (row in db.recurring().all().first()) {
                val r = row.toDomain(cats)
                val due = r.due(today)
                if (due.isEmpty()) continue
                db.expenses().insertAll(due.map { r.expenseOn(it, rates).toRow() })
                db.recurring().update(row.copy(posted = r.posted + due.size))
            }
        }
    }

    val pendingReceipts: Flow<List<PendingReceipt>> =
        db.pendingReceipts().all().map { rows -> rows.map { it.toDomain() } }

    suspend fun expense(id: Long): Expense? = db.expenses().byId(id)?.toDomain(customCategories.first())

    suspend fun addExpense(e: Expense): Long = db.expenses().insert(e.copy(id = 0).toRow())

    suspend fun updateExpense(e: Expense) = db.expenses().update(e.toRow())

    suspend fun deleteExpense(id: Long) = db.expenses().delete(id)

    suspend fun addTopUp(t: TopUp) {
        db.topUps().insert(t.copy(id = 0).toRow())
    }

    /**
     * Sets the money left to [target] by recording the difference as a top-up (negative when there is less),
     * so mistyped top-ups are fixed without touching expenses. Does nothing before a budget exists.
     */
    suspend fun correctBalance(target: Double, c: Currency, today: LocalDate = LocalDate.now()) {
        val left = balance(topUps.first(), expenses.first(), c) ?: return
        val diff = target - left
        if (abs(diff) < 0.005) return
        db.topUps().insert(TopUp(date = today, amount = diff, currency = c, rates = settings.rates.first()).toRow())
    }

    suspend fun learn(entry: DictEntry) {
        val key = normalize(entry.key)
        if (key.isNotEmpty()) db.aliases().upsert(entry.copy(key = key).toRow())
    }

    // --- Bank spends ---

    /** A bank message already taken in: what it said, where it came from and what it was read as. */
    private class Told(val spend: BankSpend, val source: SpendSource, val text: String)

    /** Bank spends told lately, so a push and an SMS about one purchase count once even after it left the inbox. */
    private val recentSpends = ArrayDeque<Told>()
    private val intakeLock = Mutex()

    val inbox: Flow<List<InboxItem>> = combine(db.inbox().all(), customCategories) { rows, cats -> rows.map { it.toDomain(cats) } }

    val autoMerchants: Flow<Set<String>> = db.autoMerchants().all().map { rows -> rows.map { it.key }.toSet() }

    suspend fun setAutoMerchant(key: String, on: Boolean) {
        if (on) db.autoMerchants().add(AutoMerchantRow(key)) else db.autoMerchants().remove(key)
    }

    /**
     * The same purchase told again: a push and an SMS about it, or the very same message posted twice.
     * Two messages from one source with different texts are two purchases (two metro fares in a row).
     */
    private fun toldAgain(a: Told, b: Told): Boolean =
        sameSpend(a.spend, b.spend) && (a.source != b.source || a.text.trim() == b.text.trim())

    /**
     * Takes a spend read from a bank message: drops it when the same purchase was already told, adds it
     * straight to the ledger for a shop the user chose, and otherwise leaves it in the inbox.
     */
    suspend fun intake(spend: BankSpend, source: SpendSource, text: String): Intake = intakeLock.withLock {
        val told = Told(spend, source, text)
        recentSpends.removeAll { java.time.Duration.between(it.spend.time, spend.time).abs() > RECENT_WINDOW }
        val waiting = inbox.first().mapNotNull { card -> card.spend?.let { Told(it, card.source, card.text) } }
        if ((waiting + recentSpends).any { toldAgain(it, told) }) return@withLock Intake.DUPLICATE
        recentSpends.addLast(told)

        val key = merchantKey(spend.merchant)
        val known = dictionary.first().resolve(key)
        val maybeDup = looksEntered(spend, expenses.first())
        val category = known?.category ?: Category.NONE
        if (!spend.transfer && !maybeDup && key in autoMerchants.first()) {
            // A shop the user chose is added even before its category is known; the resolver names it later.
            db.expenses().insert(bankExpense(spend, known?.item ?: spend.merchant, category, resolved = known != null).toRow())
            return@withLock Intake.AUTO_ADDED
        }
        db.inbox().insert(
            InboxRow(
                source = source.name, bank = spend.bank.name, text = text, time = spend.time.toString(),
                amount = spend.amount, currency = spend.currency.name, merchant = spend.merchant, card = spend.card,
                transfer = spend.transfer, item = known?.item ?: spend.merchant, category = category.name,
                resolved = known != null, maybeDup = maybeDup,
            ),
        )
        Intake.INBOX
    }

    /**
     * A message that says money went out but could not be read: kept as is for the user to fill in.
     * Returns the card's id, or null when the same unread message (or its push/SMS twin) is already waiting.
     */
    suspend fun intakeUnparsed(bank: Bank, source: SpendSource, text: String, time: LocalDateTime): Long? = intakeLock.withLock {
        val twin = inbox.first().any { card ->
            card.amount == null && card.bank == bank &&
                java.time.Duration.between(card.time, time).abs() <= UNREAD_TWIN_WINDOW &&
                (card.source != source || card.text.trim() == text.trim())
        }
        if (twin) return@withLock null
        db.inbox().insert(
            InboxRow(
                source = source.name, bank = bank.name, text = text, time = time.toString(), amount = null,
                currency = Currency.RUB.name, merchant = "", card = null, transfer = false, item = "",
                category = Category.NONE.name, resolved = false, maybeDup = false,
            ),
        )
    }

    suspend fun updateInboxGuess(id: Long, item: String, category: Category) {
        val row = db.inbox().byId(id) ?: return
        db.inbox().update(row.copy(item = item, category = category.name, resolved = true))
    }

    /** Moves a card into the ledger, as it is or as the user [edited] it, and remembers the shop. */
    suspend fun acceptInbox(id: Long, edited: Expense? = null) {
        val cats = customCategories.first()
        db.withTransaction {
            val card = db.inbox().byId(id)?.toDomain(cats) ?: return@withTransaction
            val expense = edited?.copy(id = 0, source = ExpenseSource.BANK)
                ?: card.spend?.let { bankExpense(it, card.item, card.category, card.resolved) }
                ?: return@withTransaction
            db.expenses().insert(expense.toRow())
            db.inbox().delete(id)
            val key = merchantKey(card.merchant.ifEmpty { expense.title })
            if (expense.category != Category.NONE && key.isNotEmpty()) {
                db.aliases().upsert(DictEntry(key, expense.item, expense.category).toRow())
            }
        }
    }

    /** Accepts every card that was read and does not look typed in already; the rest stay for the user. */
    suspend fun acceptAllInbox() {
        for (card in inbox.first()) if (card.amount != null && !card.maybeDup) acceptInbox(card.id)
    }

    suspend fun dismissInbox(id: Long) = db.inbox().delete(id)

    private suspend fun bankExpense(s: BankSpend, item: String, category: Category, resolved: Boolean) = Expense(
        date = s.time.toLocalDate(),
        amount = s.amount,
        currency = s.currency,
        rates = settings.rates.first(),
        title = s.merchant,
        item = item.ifEmpty { s.merchant },
        category = category,
        resolved = resolved,
        source = ExpenseSource.BANK,
    )

    suspend fun enqueueReceipt(jpeg: ByteArray): Long = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "receipts").apply { mkdirs() }
        val file = File(dir, "r${System.currentTimeMillis()}.jpg")
        file.writeBytes(jpeg)
        db.pendingReceipts().insert(PendingReceiptRow(path = file.absolutePath))
    }

    suspend fun pendingReceipt(id: Long): PendingReceipt? =
        db.pendingReceipts().byId(id)?.toDomain()

    suspend fun markReceiptFailed(id: Long, failed: Boolean = true) = db.pendingReceipts().setFailed(id, failed)

    /** Keeps what was read from the photo until the user has checked it. */
    suspend fun setReceiptResult(id: Long, r: Receipt) =
        db.pendingReceipts().setResult(id, json.encodeToString(Receipt.serializer(), r))

    suspend fun removeReceipt(id: Long) = withContext(Dispatchers.IO) {
        db.pendingReceipts().byId(id)?.let { File(it.path).delete() }
        db.pendingReceipts().delete(id)
    }

    suspend fun snapshot(): Backup = Backup(
        expenses = expenses.first(),
        topUps = topUps.first(),
        dictionary = db.aliases().all().first().map { it.toDomain(customCategories.first()) },
        rates = settings.rates.first(),
        ratesDate = settings.ratesDate.first(),
        recurring = recurring.first(),
        categories = customCategories.first().map { it.toDef() },
    )

    /** Replaces everything with the backup, all or nothing. */
    suspend fun restore(b: Backup) {
        db.withTransaction {
            db.expenses().clear()
            db.topUps().clear()
            db.aliases().clear()
            db.recurring().clear()
            db.expenses().insertAll(b.expenses.map { it.toRow() })
            db.topUps().insertAll(b.topUps.map { it.toRow() })
            db.aliases().upsertAll(b.dictionary.map { it.toRow() })
            db.recurring().insertAll(b.recurring.map { it.toRow() })
        }
        // Copies made before own categories existed have none; then the ones here stay.
        if (b.categories.isNotEmpty()) settings.setCustomCategories(b.categories)
        val rates = b.rates
        if (rates != null && rates.valid) settings.setRates(rates, b.ratesDate ?: LocalDate.now())
    }
}

val Context.repo: Repository get() = (applicationContext as App).repository

private val subItemsSerializer = ListSerializer(SubItem.serializer())
private val json = Json { ignoreUnknownKeys = true }

/** How long a told bank spend is remembered for spotting the same one again. */
private val RECENT_WINDOW: java.time.Duration = java.time.Duration.ofMinutes(10)

/** How far apart a push and an SMS about one unreadable spend may arrive. */
private val UNREAD_TWIN_WINDOW: java.time.Duration = java.time.Duration.ofMinutes(3)

private fun rates(usdRub: Double?, usdThb: Double?): Rates? =
    if (usdRub != null && usdThb != null) Rates(usdRub, usdThb) else null

private fun currency(name: String): Currency = Currency.entries.firstOrNull { it.name == name } ?: Currency.USD

private fun date(text: String): LocalDate = runCatching { LocalDate.parse(text) }.getOrElse { LocalDate.now() }

private fun ExpenseRow.toDomain(cats: List<Category>) = Expense(
    id = id,
    date = date(date),
    amount = amount,
    currency = currency(currency),
    rates = rates(usdRub, usdThb),
    title = title,
    item = item,
    category = categoryByKey(category, cats),
    lifeMonths = lifeMonths,
    resolved = resolved,
    subItems = runCatching { json.decodeFromString(subItemsSerializer, subItems) }.getOrDefault(emptyList()),
    suggestedLife = suggestedLife,
    source = ExpenseSource.entries.firstOrNull { it.name == source } ?: ExpenseSource.MANUAL,
)

private fun Expense.toRow() = ExpenseRow(
    id = id,
    date = date.toString(),
    amount = amount,
    currency = currency.name,
    usdRub = rates?.usdRub,
    usdThb = rates?.usdThb,
    title = title,
    item = item,
    category = category.name,
    lifeMonths = lifeMonths,
    resolved = resolved,
    subItems = json.encodeToString(subItemsSerializer, subItems),
    suggestedLife = suggestedLife,
    source = source.name,
)

private fun PendingReceiptRow.toDomain() = PendingReceipt(
    id = id,
    path = path,
    failed = failed,
    result = result?.let { runCatching { json.decodeFromString(Receipt.serializer(), it) }.getOrNull() },
)

private fun TopUpRow.toDomain() = TopUp(id, date(date), amount, currency(currency), rates(usdRub, usdThb))

private fun TopUp.toRow() = TopUpRow(id, date.toString(), amount, currency.name, rates?.usdRub, rates?.usdThb)

private fun RecurringRow.toDomain(cats: List<Category>) = Recurring(
    id = id,
    title = title,
    amount = amount,
    currency = currency(currency),
    category = categoryByKey(category, cats),
    period = Period.entries.firstOrNull { it.name == period } ?: Period.MONTH,
    start = date(start),
    posted = posted,
)

private fun Recurring.toRow() = RecurringRow(id, title, amount, currency.name, category.name, period.name, start.toString(), posted)

private fun AliasRow.toDomain(cats: List<Category>) = DictEntry(key, item, categoryByKey(category, cats), lifeMonths)

private fun DictEntry.toRow() = AliasRow(key, item, category.name, lifeMonths)
