package app.topor.core.llm

import app.topor.core.domain.Category
import app.topor.core.domain.Currency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class LlmParseTest {
    @Test fun parsesPlainClassification() {
        assertEquals(
            Classification("сапборд", Category.FUN, 48),
            parseClassification("""{"item":"Сапборд","category":"развлечения","life_months":48}"""),
        )
    }

    @Test fun toleratesCodeFenceProseAndStringNumbers() {
        val c = parseClassification("Вот ответ:\n```json\n{\"item\":\" сапборд \",\"category\":\"FUN\",\"life_months\":\"48\"}\n```\nГотово")!!
        assertEquals("сапборд", c.item)
        assertEquals(Category.FUN, c.category)
        assertEquals(48, c.lifeMonths)
    }

    @Test fun lifeIsNullWhenAbsentNullOrNotPositive() {
        assertNull(parseClassification("""{"item":"кофе","category":"еда вне дома","life_months":null}""")!!.lifeMonths)
        assertNull(parseClassification("""{"item":"кофе","category":"еда вне дома"}""")!!.lifeMonths)
        assertNull(parseClassification("""{"item":"кофе","category":"еда вне дома","life_months":-2}""")!!.lifeMonths)
        assertNull(parseClassification("""{"item":"кофе","category":"еда вне дома","life_months":0}""")!!.lifeMonths)
        assertNull(parseClassification("""{"item":"кофе","category":"еда вне дома","life_months":"долго"}""")!!.lifeMonths)
    }

    @Test fun absurdLifeIsCapped() {
        assertEquals(600, parseClassification("""{"item":"дом","category":"жильё","life_months":99999}""")!!.lifeMonths)
    }

    @Test fun unknownCategoryBecomesNone() {
        assertEquals(Category.NONE, parseClassification("""{"item":"x","category":"крипта"}""")!!.category)
        assertEquals(Category.NONE, parseClassification("""{"item":"x"}""")!!.category)
    }

    @Test fun unusableClassificationIsNull() {
        assertNull(parseClassification("не знаю"))
        assertNull(parseClassification(""))
        assertNull(parseClassification("""{"category":"еда"}"""))
        assertNull(parseClassification("""{"item":""}"""))
        assertNull(parseClassification("""{"item":"кофе", "category": """))
        assertNull(parseClassification("""["кофе"]"""))
    }

    @Test fun extractJsonFindsTheObject() {
        assertEquals("""{"a":{"b":1}}""", extractJson("""text {"a":{"b":1}} more"""))
        assertEquals("""{"a":"}"}""", extractJson("""{"a":"}"} trailing }"""))
        assertNull(extractJson("no json here"))
        assertNull(extractJson("{ unbalanced"))
    }

    @Test fun parsesReceiptWithMixedNumberForms() {
        val rc = parseReceipt(
            """{"store":"Big C","category":"продукты","date":"2026-11-09","currency":"THB","total":187.5,
              "items":[{"name":"свёкла","qty":1,"price":40},{"name":"ручка шариковая","qty":"1","price":"12,50"}]}""",
        )!!
        assertEquals("Big C", rc.store)
        assertEquals(Category.GROCERIES, rc.category)
        assertEquals(LocalDate.of(2026, 11, 9), rc.date)
        assertEquals(Currency.THB, rc.currency)
        assertEquals(187.5, rc.total, 1e-9)
        assertEquals(2, rc.items.size)
        assertEquals("свёкла", rc.items[0].name)
        assertEquals(12.5, rc.items[1].price, 1e-9)
        assertEquals(1.0, rc.items[1].qty, 1e-9)
    }

    @Test fun receiptWithBadOptionalFieldsIsStillValid() {
        val rc = parseReceipt("""{"store":"x","total":10,"date":"вчера","currency":"EUR","items":[{"name":"","price":5},{"name":"a"},{"name":"b","price":7}]}""")!!
        assertNull(rc.date)
        assertNull(rc.currency)
        assertEquals(Category.NONE, rc.category)
        assertEquals(listOf("b"), rc.items.map { it.name })
        assertEquals(1.0, rc.items[0].qty, 1e-9)
    }

    @Test fun receiptWithoutStoreGetsAPlaceholder() {
        assertEquals("чек", parseReceipt("""{"total":10}""")!!.store)
    }

    @Test fun unusableReceiptIsNull() {
        assertNull(parseReceipt("""{"store":"x","total":0,"items":[]}"""))
        assertNull(parseReceipt("""{"store":"x","total":"abc"}"""))
        assertNull(parseReceipt("""{"store":"x"}"""))
        assertNull(parseReceipt("это не чек"))
    }
}
