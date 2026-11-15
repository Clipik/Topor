package app.topor

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.filterToOne
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.topor.core.domain.Category
import app.topor.core.domain.Currency
import app.topor.core.domain.Expense
import app.topor.core.domain.Period
import app.topor.core.domain.Rates
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * Drives the real screens on a simulated device: amount → what → saved.
 * One scenario per class, because each needs the app in its just-installed state.
 */
abstract class EntryFlow {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    protected val repo get() = ApplicationProvider.getApplicationContext<App>().repository
    protected fun expenses(): List<Expense> = runBlocking { repo.expenses.first() }
    protected fun shown(text: String) = rule.onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().isNotEmpty()
    protected fun shownByDescription(text: String) =
        rule.onAllNodes(androidx.compose.ui.test.hasContentDescription(text)).fetchSemanticsNodes().isNotEmpty()
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class FirstExpenseTest : EntryFlow() {

    @Test fun firstExpenseAsksForRatesThenIsSavedWithItsCategory() {
        // An empty amount cannot go further.
        rule.onNodeWithContentDescription("Далее").assertIsNotEnabled()

        rule.onNode(hasSetTextAction()).performTextInput("15")
        rule.onNodeWithContentDescription("Далее").performClick()

        // No rates yet: the app sends us to set them first.
        rule.waitUntil(10_000) { shown("1 $ в рублях") }
        val fields = rule.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("100")
        fields[1].performTextInput("35")
        // Saved by itself a moment after typing, with a green check in the fields.
        rule.waitUntil(10_000) { shown("Продолжить") }
        rule.onAllNodesWithContentDescription("Сохранено")[0].assertExists()
        rule.onNodeWithText("Продолжить").performScrollTo().performClick()

        // Back on the amount screen with the number kept.
        rule.waitUntil(10_000) { shownByDescription("Далее") && shown("15") }
        rule.onNodeWithContentDescription("Далее").performClick()

        rule.waitUntil(10_000) { shownByDescription("Сохранить") }
        rule.onNode(hasSetTextAction()).performTextInput("Сонгтео")
        rule.waitUntil(10_000) { shown("транспорт") }
        rule.onNodeWithContentDescription("Сохранить").performClick()

        rule.waitUntil(10_000) { expenses().size == 1 }
        val e = expenses().single()
        assertEquals("Сонгтео", e.title)
        assertEquals("туктук", e.item)
        assertEquals(Category.TRANSPORT, e.category)
        assertEquals(15.0, e.amount, 1e-9)
        assertEquals(Currency.THB, e.currency)
        assertEquals(Rates(100.0, 35.0), e.rates)
        assertTrue(e.resolved)
        assertEquals(LocalDate.now(), e.date)

        // Back on the amount screen with an undo strip.
        rule.waitUntil(10_000) { shown("Добавлено") }
        rule.onNodeWithText("Отменить").performClick()
        rule.waitUntil(10_000) { expenses().isEmpty() }
    }

}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SuggestionTest : EntryFlow() {
    @Test fun habitualAmountIsSuggestedAndAcceptedWithoutTyping() {
        val r = Rates(100.0, 35.0)
        runBlocking {
            repo.settings.setRates(r, LocalDate.now())
            repeat(2) {
                repo.addExpense(
                    Expense(date = LocalDate.now().minusDays(1), amount = 15.0, currency = Currency.THB, rates = r, title = "сонгтео", item = "туктук", category = Category.TRANSPORT),
                )
            }
        }
        rule.waitUntil(10_000) { expenses().size == 2 && !shown("Задайте курс валют") }

        rule.onNode(hasSetTextAction()).performTextInput("15")
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Далее").performClick()

        // The grey hint is the habitual expense; saving with an empty field accepts it.
        rule.waitUntil(10_000) { shown("сонгтео") && shownByDescription("Сохранить") }
        rule.onNodeWithContentDescription("Сохранить").performClick()

        rule.waitUntil(10_000) { expenses().size == 3 }
        val newest = expenses().first()
        assertEquals("сонгтео", newest.title)
        assertEquals(Category.TRANSPORT, newest.category)
        assertEquals(LocalDate.now(), newest.date)
    }

}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class UnknownWordTest : EntryFlow() {
    @Test fun unknownWordIsSavedUncategorizedWithoutNetwork() {
        runBlocking { repo.settings.setRates(Rates(100.0, 35.0), LocalDate.now()) }
        rule.waitForIdle()

        rule.waitUntil(10_000) { !shown("Задайте курс валют") }
        rule.onNode(hasSetTextAction()).performTextInput("12,50")
        rule.onNodeWithContentDescription("Далее").performClick()
        rule.waitUntil(10_000) { shownByDescription("Сохранить") }
        rule.onNode(hasSetTextAction()).performTextInput("абракадабра")
        rule.onNodeWithContentDescription("Сохранить").performClick()

        rule.waitUntil(10_000) { expenses().size == 1 }
        val e = expenses().single()
        assertEquals(12.5, e.amount, 1e-9)
        assertEquals(Category.NONE, e.category)
        assertEquals(false, e.resolved)
        rule.onNodeWithText("Добавлено").assertIsDisplayed()
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class RecurringOwnCategoryTest : EntryFlow() {
    @Test fun ownCategoryAndRecurringSwitchAreSavedTogetherAndUndoneTogether() {
        runBlocking { repo.settings.setRates(Rates(100.0, 35.0), LocalDate.now()) }
        rule.waitUntil(10_000) { !shown("Задайте курс валют") }
        rule.onNode(hasSetTextAction()).performTextInput("300")
        rule.onNodeWithContentDescription("Далее").performClick()
        rule.waitUntil(10_000) { shownByDescription("Сохранить") }
        rule.onNode(hasSetTextAction()).performTextInput("абракадабра")

        // The last line of the category list is a field for a category of one's own.
        rule.waitUntil(10_000) { shown("без категории") }
        rule.onNodeWithText("без категории").performClick()
        rule.onAllNodes(hasSetTextAction()).filterToOne(androidx.compose.ui.test.hasText("Своя категория")).performTextInput("Питомцы")
        rule.onNodeWithContentDescription("Значок gift").performScrollTo().performClick()
        rule.onNodeWithText("Добавить").performScrollTo().performClick()
        rule.waitUntil(10_000) { shown("Питомцы") && !shown("Добавить") }

        // Recurring: a switch, then a slider that snaps from a day to a year.
        rule.onNodeWithText("Постоянная трата").performClick()
        rule.onNodeWithContentDescription("Как часто").performSemanticsAction(SemanticsActions.SetProgress) { it(Period.TWO_WEEKS.ordinal.toFloat()) }
        rule.waitUntil(10_000) { shown("каждые 2 недели") }
        rule.onNodeWithContentDescription("Сохранить").performClick()

        // Back on the amount screen once both are written.
        rule.waitUntil(10_000) { shown("Добавлено") }
        rule.waitUntil(10_000) { expenses().size == 1 && runBlocking { repo.recurring.first() }.size == 1 }
        val e = expenses().single()
        assertEquals("Питомцы", e.category.title)
        assertTrue(e.category.custom)
        assertEquals(null, e.lifeMonths)
        val r = runBlocking { repo.recurring.first() }.single()
        assertEquals(Period.TWO_WEEKS, r.period)
        assertEquals(e.category, r.category)
        assertEquals(LocalDate.now().plusWeeks(2), r.next)

        rule.onNodeWithText("Отменить").performClick()
        rule.waitUntil(10_000) { !shown("Добавлено") }
        rule.waitUntil(10_000) { expenses().isEmpty() && runBlocking { repo.recurring.first() }.isEmpty() }
        // The category stays for next time.
        assertTrue(runBlocking { repo.categories.first() }.any { it.title == "Питомцы" && it.icon == "gift" })
    }
}
