package app.topor

import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.topor.core.domain.Rates
import app.topor.core.llm.Provider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate

/** The service and model pickers, against a fake server so no real service is called. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = TestApp::class, qualifiers = "w393dp-h851dp-420dpi")
class LlmSettingsTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private lateinit var server: MockWebServer
    private val repo get() = ApplicationProvider.getApplicationContext<App>().repository
    private fun shown(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    @Before fun start() {
        server = MockWebServer().also { it.start() }
        runBlocking { repo.settings.setRates(Rates(92.0, 34.5), LocalDate.now()) }
    }

    @After fun stop() = server.shutdown()

    private fun openSettings() {
        rule.waitUntil(10_000) { !shown("Задайте курс валют") }
        rule.onNodeWithContentDescription("Меню").performClick()
        rule.onNodeWithText("Настройки").performClick()
        rule.waitUntil(10_000) { shown("Распознавание трат и чеков") }
    }

    @Test fun ownServerModelIsPickedFromTheLoadedList() {
        server.enqueue(MockResponse().setBody("""{"data":[{"id":"qwen-vl"},{"id":"llama-3"}]}"""))
        openSettings()

        // Fresh install: Decadans with its default model is preselected.
        rule.onNodeWithText("Декаданс").performScrollTo()
        rule.onNodeWithText("Claude Haiku 5.5").assertExists()
        rule.onNodeWithText("Подключите ключ Декаданса", substring = true).assertExists()

        rule.onNodeWithText("Декаданс").performClick()
        rule.onNodeWithText("Свой адрес", substring = true).performClick()
        rule.waitUntil(10_000) { shown("Адрес сервера") }
        rule.onAllNodes(hasSetTextAction()).filterToOne(hasText("http://мой-сервер:8080/v1")).performTextInput(server.url("/v1").toString())

        rule.onNodeWithText("выберите модель").performScrollTo().performClick()
        rule.waitUntil(10_000) { shown("Моделей: 2") }
        rule.onNodeWithText("qwen-vl").performClick()
        rule.waitUntil(10_000) { !shown("Моделей: 2") }

        // No save button: the choice is kept by itself a moment later.
        rule.waitUntil(10_000) { shown("Сохранено") }

        val saved = runBlocking { repo.settings.llmFields.first() }
        assertEquals(Provider.CUSTOM, saved.provider)
        assertEquals("qwen-vl", saved.model)
        assertEquals(server.url("/v1").toString(), saved.customUrl)
        assertEquals("/v1/models", server.takeRequest().path)
    }

    @Test fun switchingToClaudeShowsItsModelsAndWhereToGetAKey() {
        openSettings()
        rule.onNodeWithText("Декаданс").performScrollTo().performClick()
        rule.onNodeWithText("Anthropic (Claude)", substring = true).performClick()
        rule.waitUntil(10_000) { shown("Где взять ключ: открыть сайт Anthropic") }
        rule.onNodeWithText("Claude Opus 5.5").assertExists()

        // Without a key the picker offers the recommended models instead of calling the service.
        rule.onNodeWithText("Claude Opus 5.5").performScrollTo().performClick()
        rule.waitUntil(10_000) { shown("Введите ключ") }
        rule.onAllNodes(hasSetTextAction()).filterToOne(hasText("поиск по названию")).performTextInput("haiku")
        rule.waitUntil(10_000) { !shown("Claude Sonnet 5.5") }
        rule.onNodeWithText("Claude Haiku 5.5").performClick()
        rule.waitUntil(10_000) { !shown("Введите ключ") }
        rule.onNodeWithText("Claude Haiku 5.5").assertExists()
        assertEquals(0, server.requestCount)
    }
}
