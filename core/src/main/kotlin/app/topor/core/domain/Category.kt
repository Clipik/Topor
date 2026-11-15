package app.topor.core.domain

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.util.UUID

/**
 * A spending category: one of the built-in ones, or one the user made.
 * [name] is the stored key (the old enum name for built-ins), so it alone decides equality;
 * [icon] is a key from the app's icon set and [color] an ARGB value.
 * Stored and backed up as [name] only; the user's own categories travel separately as [CategoryDef].
 */
@Serializable(with = CategorySerializer::class)
class Category(val name: String, val title: String, val icon: String, val color: Long) {
    val custom: Boolean get() = name.startsWith(CUSTOM_PREFIX)

    override fun equals(other: Any?): Boolean = other is Category && other.name == name
    override fun hashCode(): Int = name.hashCode()
    override fun toString(): String = name

    fun toDef() = CategoryDef(name, title, icon, color)

    companion object {
        const val CUSTOM_PREFIX = "u_"

        val FOOD_OUT = Category("FOOD_OUT", "еда вне дома", "utensils", 0xFFFF9F0A)
        val GROCERIES = Category("GROCERIES", "продукты", "cart", 0xFF30D158)
        val TRANSPORT = Category("TRANSPORT", "транспорт", "bus", 0xFF0A84FF)
        val HOUSING = Category("HOUSING", "жильё", "house", 0xFFAC8E68)
        val TELECOM = Category("TELECOM", "связь", "phone", 0xFF64D2FF)
        val HEALTH = Category("HEALTH", "здоровье", "heart", 0xFFFF375F)
        val FUN = Category("FUN", "развлечения", "gamepad", 0xFFBF5AF2)
        val CLOTHES = Category("CLOTHES", "одежда", "shirt", 0xFF5E5CE6)
        val TECH = Category("TECH", "техника", "laptop", 0xFF66D4CF)
        val OTHER = Category("OTHER", "прочее", "package", 0xFFFFD60A)
        val NONE = Category("NONE", "без категории", "help", 0xFF8E8E93)

        /** The built-in categories, in picker order. */
        val entries: List<Category> = listOf(FOOD_OUT, GROCERIES, TRANSPORT, HOUSING, TELECOM, HEALTH, FUN, CLOTHES, TECH, OTHER, NONE)

        /** A new category of the user's own, with a fresh key. */
        fun create(title: String, icon: String, color: Long) =
            Category(CUSTOM_PREFIX + UUID.randomUUID().toString().take(8), title.trim(), icon, color)
    }
}

/** A category written out in full, for storing the user's own categories. */
@Serializable
data class CategoryDef(val name: String, val title: String, val icon: String, val color: Long) {
    fun toCategory() = Category(name, title, icon, color)
}

/** Kept as the bare key, the same string the old enum wrote, so earlier backups still read. */
object CategorySerializer : KSerializer<Category> {
    override val descriptor = PrimitiveSerialDescriptor("Category", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Category) = encoder.encodeString(value.name)
    override fun deserialize(decoder: Decoder): Category = categoryByKey(decoder.decodeString(), emptyList())
}

/**
 * The category stored under [key]: a built-in one, one of [custom], or (for an own category whose
 * definition is not at hand) a stand-in that keeps the key so nothing is lost on the way through.
 */
fun categoryByKey(key: String, custom: List<Category>): Category =
    Category.entries.firstOrNull { it.name == key }
        ?: custom.firstOrNull { it.name == key }
        ?: if (key.startsWith(Category.CUSTOM_PREFIX)) Category(key, "своя категория", "tag", 0xFF8E8E93) else Category.NONE

/** Finds a category by key or title (built-in or [custom]); anything unknown is [Category.NONE]. */
fun categoryOf(name: String?, custom: List<Category> = emptyList()): Category {
    val n = name?.trim()?.lowercase()?.replace('ё', 'е') ?: return Category.NONE
    return (Category.entries + custom).firstOrNull {
        it.name.lowercase() == n || it.title.lowercase().replace('ё', 'е') == n
    } ?: Category.NONE
}
