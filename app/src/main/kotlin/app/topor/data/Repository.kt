package app.topor.data

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import app.topor.App
import app.topor.core.domain.Backup
import app.topor.core.domain.Currency
import app.topor.core.domain.DictEntry
import app.topor.core.domain.Dictionary
import app.topor.core.domain.Expense
import app.topor.core.domain.Rates
import app.topor.core.domain.SEED
import app.topor.core.domain.SubItem
import app.topor.core.domain.TopUp
import app.topor.core.domain.categoryOf
import app.topor.core.domain.normalize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate

data class PendingReceipt(val id: Long, val path: String, val failed: Boolean)

/** The only door between the screens and stored data. */
class Repository(private val context: Context, secrets: Secrets = KeystoreSecrets()) {
    private val db = Room.databaseBuilder(context, Db::class.java, "topor.db").build()
    val settings = Settings(context, secrets)

    val expenses: Flow<List<Expense>> = db.expenses().all().map { rows -> rows.map { it.toDomain() } }
    val topUps: Flow<List<TopUp>> = db.topUps().all().map { rows -> rows.map { it.toDomain() } }

    /** Seed vocabulary plus everything learned; learned entries win. */
    val dictionary: Flow<Dictionary> = db.aliases().all().map { rows -> Dictionary(SEED + rows.map { it.toDomain() }) }

    val pendingReceipts: Flow<List<PendingReceipt>> =
        db.pendingReceipts().all().map { rows -> rows.map { PendingReceipt(it.id, it.path, it.failed) } }

    suspend fun expense(id: Long): Expense? = db.expenses().byId(id)?.toDomain()

    suspend fun addExpense(e: Expense): Long = db.expenses().insert(e.copy(id = 0).toRow())

    suspend fun updateExpense(e: Expense) = db.expenses().update(e.toRow())

    suspend fun deleteExpense(id: Long) = db.expenses().delete(id)

    suspend fun addTopUp(t: TopUp) {
        db.topUps().insert(t.copy(id = 0).toRow())
    }

    suspend fun learn(entry: DictEntry) {
        val key = normalize(entry.key)
        if (key.isNotEmpty()) db.aliases().upsert(entry.copy(key = key).toRow())
    }

    suspend fun enqueueReceipt(jpeg: ByteArray): Long = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "receipts").apply { mkdirs() }
        val file = File(dir, "r${System.currentTimeMillis()}.jpg")
        file.writeBytes(jpeg)
        db.pendingReceipts().insert(PendingReceiptRow(path = file.absolutePath))
    }

    suspend fun pendingReceipt(id: Long): PendingReceipt? =
        db.pendingReceipts().byId(id)?.let { PendingReceipt(it.id, it.path, it.failed) }

    suspend fun markReceiptFailed(id: Long, failed: Boolean = true) = db.pendingReceipts().setFailed(id, failed)

    suspend fun removeReceipt(id: Long) = withContext(Dispatchers.IO) {
        db.pendingReceipts().byId(id)?.let { File(it.path).delete() }
        db.pendingReceipts().delete(id)
    }

    suspend fun snapshot(): Backup = Backup(
        expenses = expenses.first(),
        topUps = topUps.first(),
        dictionary = db.aliases().all().first().map { it.toDomain() },
        rates = settings.rates.first(),
        ratesDate = settings.ratesDate.first(),
    )

    /** Replaces everything with the backup, all or nothing. */
    suspend fun restore(b: Backup) {
        db.withTransaction {
            db.expenses().clear()
            db.topUps().clear()
            db.aliases().clear()
            db.expenses().insertAll(b.expenses.map { it.toRow() })
            db.topUps().insertAll(b.topUps.map { it.toRow() })
            db.aliases().upsertAll(b.dictionary.map { it.toRow() })
        }
        val rates = b.rates
        if (rates != null && rates.valid) settings.setRates(rates, b.ratesDate ?: LocalDate.now())
    }
}

val Context.repo: Repository get() = (applicationContext as App).repository

private val subItemsSerializer = ListSerializer(SubItem.serializer())
private val json = Json { ignoreUnknownKeys = true }

private fun rates(usdRub: Double?, usdThb: Double?): Rates? =
    if (usdRub != null && usdThb != null) Rates(usdRub, usdThb) else null

private fun currency(name: String): Currency = Currency.entries.firstOrNull { it.name == name } ?: Currency.USD

private fun date(text: String): LocalDate = runCatching { LocalDate.parse(text) }.getOrElse { LocalDate.now() }

private fun ExpenseRow.toDomain() = Expense(
    id = id,
    date = date(date),
    amount = amount,
    currency = currency(currency),
    rates = rates(usdRub, usdThb),
    title = title,
    item = item,
    category = categoryOf(category),
    lifeMonths = lifeMonths,
    resolved = resolved,
    subItems = runCatching { json.decodeFromString(subItemsSerializer, subItems) }.getOrDefault(emptyList()),
    suggestedLife = suggestedLife,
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
)

private fun TopUpRow.toDomain() = TopUp(id, date(date), amount, currency(currency), rates(usdRub, usdThb))

private fun TopUp.toRow() = TopUpRow(id, date.toString(), amount, currency.name, rates?.usdRub, rates?.usdThb)

private fun AliasRow.toDomain() = DictEntry(key, item, categoryOf(category), lifeMonths)

private fun DictEntry.toRow() = AliasRow(key, item, category.name, lifeMonths)
