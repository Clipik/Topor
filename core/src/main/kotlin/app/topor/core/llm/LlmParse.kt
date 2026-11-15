package app.topor.core.llm

import app.topor.core.bank.Bank
import app.topor.core.bank.BankSpend
import app.topor.core.domain.Category
import app.topor.core.domain.Currency
import app.topor.core.domain.Receipt
import app.topor.core.domain.SubItem
import app.topor.core.domain.categoryOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.LocalDateTime

data class Classification(val item: String, val category: Category, val lifeMonths: Int?)

/** Longest service life we accept from a model, in months (50 years). */
const val MAX_LIFE_MONTHS = 600

/** Pulls the first balanced `{...}` out of a model reply that may be wrapped in prose or a code fence. */
fun extractJson(content: String): String? {
    val start = content.indexOf('{')
    if (start < 0) return null
    var depth = 0
    var inString = false
    var escaped = false
    for (i in start until content.length) {
        val ch = content[i]
        if (inString) {
            when {
                escaped -> escaped = false
                ch == '\\' -> escaped = true
                ch == '"' -> inString = false
            }
        } else when (ch) {
            '"' -> inString = true
            '{' -> depth++
            '}' -> if (--depth == 0) return content.substring(start, i + 1)
        }
    }
    return null
}

private fun parseObject(content: String): JsonObject? {
    val json = extractJson(content) ?: return null
    return try {
        Json.parseToJsonElement(json) as? JsonObject
    } catch (e: Exception) {
        null
    }
}

private fun JsonElement?.text(): String? =
    (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonElement?.number(): Double? =
    text()?.replace(',', '.')?.filterNot { it.isWhitespace() }?.toDoubleOrNull()?.takeIf { it.isFinite() }

fun parseClassification(content: String): Classification? {
    val o = parseObject(content) ?: return null
    val item = o["item"].text()?.lowercase() ?: return null
    val life = o["life_months"].number()?.toInt()?.takeIf { it > 0 }?.coerceAtMost(MAX_LIFE_MONTHS)
    return Classification(item, categoryOf(o["category"].text()), life)
}

fun parseReceipt(content: String): Receipt? {
    val o = parseObject(content) ?: return null
    val total = o["total"].number()?.takeIf { it > 0 } ?: return null
    val items = (o["items"] as? JsonArray).orEmpty().mapNotNull { el ->
        val line = el as? JsonObject ?: return@mapNotNull null
        val name = line["name"].text() ?: return@mapNotNull null
        val price = line["price"].number() ?: return@mapNotNull null
        SubItem(name, line["qty"].number()?.takeIf { it > 0 } ?: 1.0, price)
    }
    return Receipt(
        store = o["store"].text() ?: "чек",
        category = categoryOf(o["category"].text()),
        date = o["date"].text()?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
        currency = o["currency"].text()?.uppercase()?.let { code -> Currency.entries.firstOrNull { it.name == code } },
        total = total,
        items = items,
    )
}

/** A model's reading of a bank message: Ok(null) when it is not a spend, Fail when the reply makes no sense. */
fun parseBankReply(content: String, bank: Bank, time: LocalDateTime): LlmResult<BankSpend?> {
    val o = parseObject(content) ?: return LlmResult.Fail("Модель ответила не в том формате")
    val spend = o["spend"].text()?.lowercase() ?: return LlmResult.Fail("Модель ответила не в том формате")
    if (spend != "true") return LlmResult.Ok(null)
    val amount = o["amount"].number()?.takeIf { it > 0 } ?: return LlmResult.Fail("Модель не нашла сумму")
    val code = o["currency"].text()?.uppercase() ?: "RUB"
    val currency = Currency.entries.firstOrNull { it.name == code } ?: return LlmResult.Fail("Валюта $code не поддерживается")
    val transfer = o["transfer"].text()?.lowercase() == "true"
    return LlmResult.Ok(BankSpend(amount, currency, o["merchant"].text() ?: "", null, time, bank, transfer))
}
