package app.topor.core.domain

import kotlinx.serialization.Serializable
import java.time.LocalDate
import kotlin.math.abs

/** A recognized shop receipt: one expense ([store], [total]) with its lines. */
@Serializable
data class Receipt(
    val store: String,
    val category: Category,
    @Serializable(with = LocalDateSerializer::class) val date: LocalDate?,
    val currency: Currency?,
    val total: Double,
    val items: List<SubItem>,
)

/** True when the lines do not add up to the total (more than 1% off). A receipt without lines has nothing to compare. */
fun Receipt.totalMismatch(): Boolean =
    items.isNotEmpty() && abs(items.sumOf { it.price } - total) > 0.01 * total
