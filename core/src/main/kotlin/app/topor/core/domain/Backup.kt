package app.topor.core.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate

const val BACKUP_VERSION = 1

/** Everything the app stores, as one file. */
@Serializable
data class Backup(
    val version: Int = BACKUP_VERSION,
    val expenses: List<Expense>,
    val topUps: List<TopUp>,
    val dictionary: List<DictEntry>,
    val rates: Rates?,
    @Serializable(with = LocalDateSerializer::class) val ratesDate: LocalDate?,
    /** Absent in copies made before recurring payments existed. */
    val recurring: List<Recurring> = emptyList(),
    /** The user's own categories; absent in copies made before they existed. */
    val categories: List<CategoryDef> = emptyList(),
)

private val backupJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = true
}

fun encodeBackup(b: Backup): String = backupJson.encodeToString(Backup.serializer(), b)

/** Null for anything that is not a complete backup of the current format version. */
fun decodeBackup(json: String): Backup? = try {
    backupJson.decodeFromString(Backup.serializer(), json).takeIf { it.version == BACKUP_VERSION }
} catch (e: Exception) {
    null
}
