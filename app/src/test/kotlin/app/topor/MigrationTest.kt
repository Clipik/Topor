package app.topor

import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.topor.core.domain.ExpenseSource
import app.topor.data.PendingReceipt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A phone updated from the version before bank capture keeps its expenses and gets the new tables. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MigrationTest {
    private val v2 = listOf(
        "CREATE TABLE IF NOT EXISTS `expense` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` TEXT NOT NULL, `amount` REAL NOT NULL, `currency` TEXT NOT NULL, `usdRub` REAL, `usdThb` REAL, `title` TEXT NOT NULL, `item` TEXT NOT NULL, `category` TEXT NOT NULL, `lifeMonths` INTEGER, `resolved` INTEGER NOT NULL, `subItems` TEXT NOT NULL, `suggestedLife` INTEGER)",
        "CREATE TABLE IF NOT EXISTS `alias` (`key` TEXT NOT NULL, `item` TEXT NOT NULL, `category` TEXT NOT NULL, `lifeMonths` INTEGER, PRIMARY KEY(`key`))",
        "CREATE TABLE IF NOT EXISTS `topup` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` TEXT NOT NULL, `amount` REAL NOT NULL, `currency` TEXT NOT NULL, `usdRub` REAL, `usdThb` REAL)",
        "CREATE TABLE IF NOT EXISTS `pending_receipt` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `path` TEXT NOT NULL, `failed` INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS `recurring` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `amount` REAL NOT NULL, `currency` TEXT NOT NULL, `category` TEXT NOT NULL, `period` TEXT NOT NULL, `start` TEXT NOT NULL, `posted` INTEGER NOT NULL)",
    )

    @Test fun version2DatabaseOpensWithInboxTables() {
        val app = ApplicationProvider.getApplicationContext<App>()
        val file = app.getDatabasePath("topor.db").apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            v2.forEach(db::execSQL)
            db.execSQL(
                "INSERT INTO expense (date, amount, currency, usdRub, usdThb, title, item, category, lifeMonths, resolved, subItems, suggestedLife) " +
                    "VALUES ('2026-11-10', 100.0, 'RUB', NULL, NULL, 'кофе', 'кофе', 'FOOD_OUT', NULL, 1, '[]', NULL)",
            )
            db.execSQL("INSERT INTO pending_receipt (path, failed) VALUES ('/r1.jpg', 1)")
            db.version = 2
        }

        val expenses = runBlocking { app.repository.expenses.first() }
        assertEquals(1, expenses.size)
        assertEquals(ExpenseSource.MANUAL, expenses[0].source)
        assertEquals(PendingReceipt(1, "/r1.jpg", failed = true), runBlocking { app.repository.pendingReceipt(1) })

        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { c ->
                val tables = buildList { while (c.moveToNext()) add(c.getString(0)) }
                assertTrue(tables.toString(), "inbox" in tables && "auto_merchant" in tables)
            }
        }
    }
}
