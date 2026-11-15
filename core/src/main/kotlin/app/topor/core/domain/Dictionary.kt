package app.topor.core.domain

import app.topor.core.domain.Category.Companion.CLOTHES
import app.topor.core.domain.Category.Companion.FOOD_OUT
import app.topor.core.domain.Category.Companion.FUN
import app.topor.core.domain.Category.Companion.GROCERIES
import app.topor.core.domain.Category.Companion.HEALTH
import app.topor.core.domain.Category.Companion.HOUSING
import app.topor.core.domain.Category.Companion.OTHER
import app.topor.core.domain.Category.Companion.TECH
import app.topor.core.domain.Category.Companion.TELECOM
import app.topor.core.domain.Category.Companion.TRANSPORT
import kotlinx.serialization.Serializable

/** One synonym: normalized [key] → canonical [item] → [category], with an optional service life. */
@Serializable
data class DictEntry(val key: String, val item: String, val category: Category, val lifeMonths: Int? = null)

/** Synonym lookup. Later entries override earlier ones with the same key. */
class Dictionary(entries: List<DictEntry>) {
    private val byKey: Map<String, DictEntry> = LinkedHashMap<String, DictEntry>().apply {
        for (e in entries) {
            val k = normalize(e.key)
            if (k.isNotEmpty()) put(k, e.copy(key = k))
        }
    }

    val items: List<String> = byKey.values.map { it.item }.distinct()

    /** Exact key match only, no typo tolerance. */
    fun exact(text: String): DictEntry? = byKey[normalize(text)]

    fun resolve(text: String): DictEntry? {
        val q = normalize(text)
        if (q.isEmpty()) return null
        byKey[q]?.let { return it }

        val limit = when {
            q.length < 4 -> return null
            q.length <= 5 -> 1
            else -> 2
        }
        var best = limit + 1
        var hits = emptyList<DictEntry>()
        for ((k, e) in byKey) {
            if (kotlin.math.abs(k.length - q.length) > limit) continue
            val dist = levenshtein(q, k)
            if (dist < best) { best = dist; hits = listOf(e) } else if (dist == best && dist <= limit) hits = hits + e
        }
        if (best > limit) return null
        return if (hits.map { it.item }.distinct().size == 1) hits.first() else null
    }
}

private fun seed(item: String, category: Category, life: Int?, vararg keys: String): List<DictEntry> =
    (listOf(item) + keys).map { DictEntry(normalize(it), item, category, life) }.distinctBy { it.key }

/** Starter vocabulary for everyday spending in Thailand and Russia. */
val SEED: List<DictEntry> = listOf(
    // транспорт
    seed("туктук", TRANSPORT, null, "тук-тук", "сонгтео", "сонгтэу", "tuktuk", "songthaew"),
    seed("такси", TRANSPORT, null, "грэб", "граб", "grab", "болт", "bolt", "яндекс такси"),
    seed("байк", TRANSPORT, null, "аренда байка", "скутер", "мопед"),
    seed("бензин", TRANSPORT, null, "заправка", "топливо"),
    seed("автобус", TRANSPORT, null, "маршрутка"),
    seed("метро", TRANSPORT, null, "bts", "mrt"),
    seed("паром", TRANSPORT, null, "лодка"),
    seed("авиабилет", TRANSPORT, null, "самолёт", "билет на самолёт", "перелёт"),
    // еда вне дома
    seed("кофе", FOOD_OUT, null, "капучино", "латте", "американо"),
    seed("чай", FOOD_OUT, null),
    seed("завтрак", FOOD_OUT, null),
    seed("обед", FOOD_OUT, null, "ланч"),
    seed("ужин", FOOD_OUT, null),
    seed("ресторан", FOOD_OUT, null, "кафе", "макашница", "стритфуд"),
    seed("доставка еды", FOOD_OUT, null, "foodpanda", "grabfood"),
    seed("пиво", FOOD_OUT, null, "бар"),
    // продукты
    seed("севен", GROCERIES, null, "7-eleven", "711", "7/11", "seven"),
    seed("продукты", GROCERIES, null, "магазин", "супермаркет", "макро", "makro", "лотус", "lotus", "биг си", "bigc", "рынок"),
    seed("вода", GROCERIES, null, "питьевая вода"),
    seed("фрукты", GROCERIES, null, "овощи"),
    // жильё
    seed("аренда", HOUSING, null, "квартира", "кондо", "жильё", "отель", "хостел"),
    seed("электричество", HOUSING, null, "свет"),
    seed("коммуналка", HOUSING, null, "счёт за воду"),
    seed("стирка", HOUSING, null, "прачечная"),
    seed("уборка", HOUSING, null),
    // связь
    seed("интернет", TELECOM, null, "wifi", "вайфай"),
    seed("связь", TELECOM, null, "симка", "сим-карта", "мобильная связь"),
    seed("подписка", TELECOM, null, "vpn", "впн"),
    // здоровье
    seed("аптека", HEALTH, null, "лекарства", "таблетки"),
    seed("врач", HEALTH, null, "клиника", "больница", "стоматолог", "анализы"),
    seed("массаж", HEALTH, null),
    seed("спортзал", HEALTH, null, "зал", "фитнес"),
    seed("стрижка", HEALTH, null, "парикмахер", "барбер"),
    // развлечения
    seed("кино", FUN, null),
    seed("экскурсия", FUN, null, "тур"),
    seed("сапборд", FUN, 48, "сап", "sup"),
    // одежда
    seed("одежда", CLOTHES, 24, "футболка", "шорты", "штаны"),
    seed("обувь", CLOTHES, 24, "кроссовки", "шлёпки", "сандалии"),
    // техника
    seed("ноутбук", TECH, 60, "макбук", "лэптоп"),
    seed("телефон", TECH, 36, "смартфон", "айфон"),
    seed("наушники", TECH, 36),
    seed("зарядка", TECH, 24, "кабель", "пауэрбанк"),
    // прочее
    seed("виза", OTHER, null, "визаран", "продление визы"),
    seed("подарок", OTHER, null),
    seed("чаевые", OTHER, null),
).flatten().distinctBy { it.key }
