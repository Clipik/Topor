package app.topor

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.topor.bank.BankAccess
import app.topor.bank.joinSmsParts
import app.topor.bank.notificationText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BankSourcesTest {
    @Test fun bigTextWinsAndTitleIsNotRepeated() {
        assertEquals("Сбер Покупка 1 250р PYATEROCHKA", notificationText("Сбер", "Покупка 1 250р…", "Покупка 1 250р PYATEROCHKA"))
        assertEquals("Покупка 1 250р", notificationText("Покупка 1 250р", "Покупка 1 250р", null))
        assertEquals("Покупка 1 250р", notificationText(null, "Покупка 1 250р", null))
    }

    @Test fun multipartSmsIsJoinedPerSender() {
        val joined = joinSmsParts(listOf("900" to "Покупка 1 250р ", "Tinkoff" to "Оплата 10 RUB", "900" to "PYATEROCHKA"))
        assertEquals(mapOf("900" to "Покупка 1 250р PYATEROCHKA", "Tinkoff" to "Оплата 10 RUB"), joined)
    }

    @Test fun smsReceiverIsOffUntilTurnedOn() {
        val context = ApplicationProvider.getApplicationContext<App>()
        assertFalse(BankAccess.smsEnabled(context))
        BankAccess.setSmsEnabled(context, true)
        assertTrue(BankAccess.smsEnabled(context))
        BankAccess.setSmsEnabled(context, false)
        assertFalse(BankAccess.smsEnabled(context))
    }
}
