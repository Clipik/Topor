package app.topor.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DictionaryTest {
    private val d = Dictionary(SEED)

    @Test fun normalizeDropsCasePunctuationAndYo() {
        assertEquals("туктук", normalize("Тук-Тук"))
        assertEquals("туктук", normalize(" тук тук! "))
        assertEquals("еж", normalize("Ёж"))
        assertEquals("7eleven", normalize("7-Eleven"))
        assertEquals("", normalize(" -! "))
    }

    @Test fun levenshteinDistances() {
        assertEquals(0, levenshtein("кофе", "кофе"))
        assertEquals(1, levenshtein("сонгтео", "сонгтэо"))
        assertEquals(3, levenshtein("", "чай"))
        assertEquals(2, levenshtein("такси", "тикса"))
    }

    @Test fun synonymsResolveToOneItemAndCategory() {
        for (s in listOf("тук-тук", "туктук", "сонгтео", "Сонгтео")) {
            val e = d.resolve(s)!!
            assertEquals("туктук", e.item)
            assertEquals(Category.TRANSPORT, e.category)
        }
    }

    @Test fun typoInLongWordStillResolves() {
        assertEquals("туктук", d.resolve("сонгтэо")!!.item)
    }

    @Test fun shortWordsNeedExactMatch() {
        assertEquals("чай", d.resolve("чай")!!.item)
        assertNull(d.resolve("чат"))
    }

    @Test fun unknownAndEmptyGiveNull() {
        assertNull(d.resolve("абракадабра"))
        assertNull(d.resolve(""))
        assertNull(d.resolve(" - "))
    }

    @Test fun ambiguousFuzzyMatchGivesNull() {
        val amb = Dictionary(
            listOf(
                DictEntry("кофта", "кофта", Category.CLOTHES),
                DictEntry("кофча", "кофе", Category.FOOD_OUT),
            ),
        )
        assertNull(amb.resolve("кофна"))
    }

    @Test fun laterEntriesOverrideEarlierByKey() {
        val custom = Dictionary(SEED + DictEntry("кофе", "кофе", Category.GROCERIES))
        assertEquals(Category.GROCERIES, custom.resolve("кофе")!!.category)
    }

    @Test fun keysAreStoredNormalized() {
        val custom = Dictionary(listOf(DictEntry("Сап-Борд", "сапборд", Category.FUN, 48)))
        assertEquals(48, custom.resolve("сапборд")!!.lifeMonths)
    }

    @Test fun seedHasDurablesAndUniqueItems() {
        assertEquals(60, d.resolve("ноутбук")!!.lifeMonths)
        assertEquals(36, d.resolve("телефон")!!.lifeMonths)
        assertEquals(Category.GROCERIES, d.resolve("7-eleven")!!.category)
        assertEquals("севен", d.resolve("711")!!.item)
        assertTrue(d.items.contains("туктук"))
        assertEquals(d.items.size, d.items.toSet().size)
        assertTrue(SEED.size >= 50)
    }

    @Test fun seedKeysAreAlreadyNormalizedAndUnique() {
        for (e in SEED) assertEquals(e.key, normalize(e.key))
        assertEquals(SEED.size, SEED.map { it.key }.toSet().size)
    }

    @Test fun exactIgnoresFuzzyMatches() {
        assertEquals("туктук", d.exact("Сонгтео")!!.item)
        assertNull(d.exact("сонгтэо"))
        assertNull(d.exact(""))
    }
}
