package app.topor.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryTest {
    @Test fun ownCategoryIsFoundByKeyAndTitle() {
        val pets = Category.create("Питомцы", "paw", 0xFF30D158)
        assertTrue(pets.custom)
        assertEquals(pets, categoryByKey(pets.name, listOf(pets)))
        assertEquals("Питомцы", categoryByKey(pets.name, listOf(pets)).title)
        assertEquals(pets, categoryOf("питомцы", listOf(pets)))
        assertEquals(Category.HOUSING, categoryByKey("HOUSING", listOf(pets)))
        assertEquals(Category.NONE, categoryByKey("WHATEVER", emptyList()))
    }

    @Test fun backupKeepsOwnCategoryKeysAndDefinitions() {
        val pets = Category.create("Питомцы", "paw", 0xFF30D158)
        val e = Expense(date = java.time.LocalDate.of(2026, 1, 1), amount = 5.0, currency = Currency.USD, rates = null, title = "корм", item = "корм", category = pets)
        val b = Backup(expenses = listOf(e), topUps = emptyList(), dictionary = emptyList(), rates = null, ratesDate = null, categories = listOf(pets.toDef()))
        val back = decodeBackup(encodeBackup(b))!!
        assertEquals(pets.name, back.expenses.single().category.name)
        assertEquals(pets.toDef(), back.categories.single())
        assertTrue("\"category\": \"HOUSING\"" in encodeBackup(b.copy(expenses = listOf(e.copy(category = Category.HOUSING)))))
    }
}
