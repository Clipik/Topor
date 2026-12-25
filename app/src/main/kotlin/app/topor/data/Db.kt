package app.topor.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "expense")
data class ExpenseRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String,
    val amount: Double,
    val currency: String,
    val usdRub: Double?,
    val usdThb: Double?,
    val title: String,
    val item: String,
    val category: String,
    val lifeMonths: Int?,
    val resolved: Boolean,
    /** Receipt lines as a JSON array; empty array for ordinary expenses. */
    val subItems: String,
    val suggestedLife: Int?,
    /** [app.topor.core.domain.ExpenseSource] name. */
    @ColumnInfo(defaultValue = "MANUAL") val source: String = "MANUAL",
)

@Entity(tableName = "alias")
data class AliasRow(
    @PrimaryKey val key: String,
    val item: String,
    val category: String,
    val lifeMonths: Int?,
)

@Entity(tableName = "topup")
data class TopUpRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String,
    val amount: Double,
    val currency: String,
    val usdRub: Double?,
    val usdThb: Double?,
)

@Entity(tableName = "recurring")
data class RecurringRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val amount: Double,
    val currency: String,
    val category: String,
    val period: String,
    /** Date of the first payment. */
    val start: String,
    /** How many payments have already been written down as expenses. */
    val posted: Int,
)

@Entity(tableName = "pending_receipt")
data class PendingReceiptRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val path: String,
    val failed: Boolean = false,
    /** What the model read, as [app.topor.core.domain.Receipt] JSON; null until it is recognized. */
    val result: String? = null,
)

/** A spend caught from a bank message, waiting to be accepted. [amount] is null when the text could not be read. */
@Entity(tableName = "inbox")
data class InboxRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val source: String,
    val bank: String,
    val text: String,
    /** ISO local date-time of the purchase. */
    val time: String,
    val amount: Double?,
    val currency: String,
    val merchant: String,
    val card: String?,
    val transfer: Boolean,
    val item: String,
    val category: String,
    val resolved: Boolean,
    val maybeDup: Boolean,
)

/** A shop whose bank spends go straight into the ledger. */
@Entity(tableName = "auto_merchant")
data class AutoMerchantRow(@PrimaryKey val key: String)

@Dao
interface InboxDao {
    @Query("SELECT * FROM inbox ORDER BY time DESC, id DESC")
    fun all(): Flow<List<InboxRow>>

    @Query("SELECT * FROM inbox WHERE id = :id")
    suspend fun byId(id: Long): InboxRow?

    @Insert
    suspend fun insert(row: InboxRow): Long

    @Update
    suspend fun update(row: InboxRow)

    @Query("DELETE FROM inbox WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface AutoMerchantDao {
    @Query("SELECT * FROM auto_merchant ORDER BY `key`")
    fun all(): Flow<List<AutoMerchantRow>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun add(row: AutoMerchantRow)

    @Query("DELETE FROM auto_merchant WHERE `key` = :key")
    suspend fun remove(key: String)
}

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM expense ORDER BY date DESC, id DESC")
    fun all(): Flow<List<ExpenseRow>>

    @Query("SELECT * FROM expense WHERE id = :id")
    suspend fun byId(id: Long): ExpenseRow?

    @Insert
    suspend fun insert(row: ExpenseRow): Long

    @Insert
    suspend fun insertAll(rows: List<ExpenseRow>)

    @Update
    suspend fun update(row: ExpenseRow)

    @Query("DELETE FROM expense WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM expense")
    suspend fun clear()
}

@Dao
interface AliasDao {
    @Query("SELECT * FROM alias")
    fun all(): Flow<List<AliasRow>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: AliasRow)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<AliasRow>)

    @Query("DELETE FROM alias")
    suspend fun clear()
}

@Dao
interface TopUpDao {
    @Query("SELECT * FROM topup ORDER BY date, id")
    fun all(): Flow<List<TopUpRow>>

    @Insert
    suspend fun insert(row: TopUpRow): Long

    @Insert
    suspend fun insertAll(rows: List<TopUpRow>)

    @Query("DELETE FROM topup")
    suspend fun clear()
}

@Dao
interface PendingReceiptDao {
    @Query("SELECT * FROM pending_receipt ORDER BY id")
    fun all(): Flow<List<PendingReceiptRow>>

    @Query("SELECT * FROM pending_receipt WHERE id = :id")
    suspend fun byId(id: Long): PendingReceiptRow?

    @Insert
    suspend fun insert(row: PendingReceiptRow): Long

    @Query("UPDATE pending_receipt SET failed = :failed WHERE id = :id")
    suspend fun setFailed(id: Long, failed: Boolean)

    @Query("UPDATE pending_receipt SET result = :result, failed = 0 WHERE id = :id")
    suspend fun setResult(id: Long, result: String)

    @Query("DELETE FROM pending_receipt WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface RecurringDao {
    @Query("SELECT * FROM recurring ORDER BY id")
    fun all(): Flow<List<RecurringRow>>

    @Query("SELECT * FROM recurring WHERE id = :id")
    suspend fun byId(id: Long): RecurringRow?

    @Insert
    suspend fun insert(row: RecurringRow): Long

    @Insert
    suspend fun insertAll(rows: List<RecurringRow>)

    @Update
    suspend fun update(row: RecurringRow)

    @Query("DELETE FROM recurring WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM recurring")
    suspend fun clear()
}

@Database(
    entities = [
        ExpenseRow::class, AliasRow::class, TopUpRow::class, PendingReceiptRow::class, RecurringRow::class,
        InboxRow::class, AutoMerchantRow::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class Db : RoomDatabase() {
    abstract fun expenses(): ExpenseDao
    abstract fun aliases(): AliasDao
    abstract fun topUps(): TopUpDao
    abstract fun pendingReceipts(): PendingReceiptDao
    abstract fun recurring(): RecurringDao
    abstract fun inbox(): InboxDao
    abstract fun autoMerchants(): AutoMerchantDao
}

/** Version 2 adds recurring payments; nothing else changes. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `recurring` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, " +
                "`amount` REAL NOT NULL, `currency` TEXT NOT NULL, `category` TEXT NOT NULL, `period` TEXT NOT NULL, " +
                "`start` TEXT NOT NULL, `posted` INTEGER NOT NULL)",
        )
    }
}

/** Version 3 adds bank capture: where each expense came from, the inbox, and shops added without asking. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `expense` ADD COLUMN `source` TEXT NOT NULL DEFAULT 'MANUAL'")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `inbox` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `source` TEXT NOT NULL, " +
                "`bank` TEXT NOT NULL, `text` TEXT NOT NULL, `time` TEXT NOT NULL, `amount` REAL, `currency` TEXT NOT NULL, " +
                "`merchant` TEXT NOT NULL, `card` TEXT, `transfer` INTEGER NOT NULL, `item` TEXT NOT NULL, `category` TEXT NOT NULL, " +
                "`resolved` INTEGER NOT NULL, `maybeDup` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE TABLE IF NOT EXISTS `auto_merchant` (`key` TEXT NOT NULL, PRIMARY KEY(`key`))")
    }
}

/** Version 4 keeps what was read from a receipt, so it waits for the user even if the app was closed meanwhile. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `pending_receipt` ADD COLUMN `result` TEXT")
    }
}
