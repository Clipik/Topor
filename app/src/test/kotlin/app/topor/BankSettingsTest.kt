package app.topor

import android.Manifest
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.topor.bank.BankAccess
import app.topor.ui.BankSettingsSection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BankSettingsTest {
    @get:Rule val rule = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<App>()
    private fun shown(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    @Test fun sectionExplainsRestrictedSettings() {
        rule.setContent { BankSettingsSection() }
        assertTrue(shown("Пуши банков"))
        assertTrue(shown("SMS банков"))
        assertTrue(shown("Разрешить ограниченные настройки"))
    }

    @Test fun smsSwitchTurnsTheReceiverOnWhenAllowed() {
        shadowOf(app).grantPermissions(Manifest.permission.RECEIVE_SMS)
        rule.setContent { BankSettingsSection() }
        rule.onNodeWithContentDescription("SMS банков").performClick()
        rule.waitUntil(5_000) { BankAccess.smsEnabled(app) }
    }

    @Test fun autoShopIsListedAndRemoved() {
        runBlocking { app.repository.setAutoMerchant("pyaterochka", true) }
        rule.setContent { BankSettingsSection() }
        rule.waitUntil(5_000) { shown("pyaterochka") }
        assertTrue(shown("Добавляются без подтверждения"))
        rule.onNodeWithContentDescription("Убрать pyaterochka").performClick()
        rule.waitUntil(5_000) { runBlocking { app.repository.autoMerchants.first() }.isEmpty() }
    }
}
