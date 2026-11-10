package app.topor.core.domain

import kotlinx.serialization.Serializable

@Serializable
enum class Category(val title: String) {
    FOOD_OUT("еда вне дома"),
    GROCERIES("продукты"),
    TRANSPORT("транспорт"),
    HOUSING("жильё"),
    TELECOM("связь"),
    HEALTH("здоровье"),
    FUN("развлечения"),
    CLOTHES("одежда"),
    TECH("техника"),
    OTHER("прочее"),
    NONE("без категории"),
}

/** Finds a category by enum name or Russian title; anything unknown is [Category.NONE]. */
fun categoryOf(name: String?): Category {
    val n = name?.trim()?.lowercase()?.replace('ё', 'е') ?: return Category.NONE
    return Category.entries.firstOrNull {
        it.name.lowercase() == n || it.title.replace('ё', 'е') == n
    } ?: Category.NONE
}
