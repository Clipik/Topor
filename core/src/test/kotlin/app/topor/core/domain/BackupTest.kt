package app.topor.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class BackupTest {
    private val r = Rates(100.0, 35.0)
    private val day = LocalDate.of(2026, 11, 10)
    private val sample = Backup(
        expenses = listOf(
            Expense(
                id = 7, date = day, amount = 187.5, currency = Currency.THB, rates = r,
                title = "Big C", item = "big c", category = Category.GROCERIES,
                subItems = listOf(SubItem("свёкла", 1.0, 40.0), SubItem("ручка шариковая", 1.0, 12.5)),
            ),
            Expense(date = day, amount = 1826.0, currency = Currency.USD, rates = null, title = "ноутбук", item = "ноутбук", category = Category.TECH, lifeMonths = 60, resolved = false, suggestedLife = 48, source = ExpenseSource.BANK),
        ),
        topUps = listOf(TopUp(id = 1, date = day, amount = 3000.0, currency = Currency.USD, rates = r)),
        dictionary = listOf(DictEntry("сапборд", "сапборд", Category.FUN, 48)),
        rates = r,
        ratesDate = day,
        recurring = listOf(Recurring(id = 3, title = "Аренда", amount = 12_000.0, currency = Currency.THB, category = Category.HOUSING, period = Period.MONTH, start = day, posted = 2)),
    )

    @Test fun copiesWithoutRecurringPaymentsStillOpen() {
        val json = encodeBackup(sample.copy(recurring = emptyList())).replace(Regex(""",\s*"recurring": \[\s*]"""), "")
        assertNull(Regex("recurring").find(json))
        assertEquals(sample.copy(recurring = emptyList()), decodeBackup(json))
    }

    @Test fun oldBackupReadsAsManual() {
        val json = encodeBackup(sample).replace(Regex(""",\s*"source": "[A-Z]+""""), "")
        assertNull(Regex("\"source\"").find(json))
        assertEquals(listOf(ExpenseSource.MANUAL, ExpenseSource.MANUAL), decodeBackup(json)!!.expenses.map { it.source })
    }

    @Test fun roundTripKeepsEverything() {
        assertEquals(sample, decodeBackup(encodeBackup(sample)))
    }

    @Test fun emptyBackupRoundTrips() {
        val empty = Backup(expenses = emptyList(), topUps = emptyList(), dictionary = emptyList(), rates = null, ratesDate = null)
        assertEquals(empty, decodeBackup(encodeBackup(empty)))
    }

    @Test fun truncatedFileIsRejected() {
        val json = encodeBackup(sample)
        assertNull(decodeBackup(json.substring(0, json.length / 2)))
    }

    @Test fun foreignOrEmptyFilesAreRejected() {
        assertNull(decodeBackup(""))
        assertNull(decodeBackup("{}"))
        assertNull(decodeBackup("[1,2,3]"))
        assertNull(decodeBackup("""{"version":1}"""))
        assertNull(decodeBackup("not json at all"))
    }

    @Test fun otherFormatVersionIsRejected() {
        assertNull(decodeBackup(encodeBackup(sample.copy(version = 2))))
    }

    @Test fun unknownFieldsAreIgnored() {
        val json = encodeBackup(sample).replaceFirst("{", """{"madeBy":"future version",""")
        assertNotNull(decodeBackup(json))
    }

    @Test fun badDateInsideIsRejectedNotThrown() {
        val json = encodeBackup(sample).replace("2026-11-10", "10.11.2026")
        assertNull(decodeBackup(json))
    }
}
