package app.topor.bank

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import app.topor.App
import app.topor.core.bank.SpendSource
import app.topor.core.bank.bankBySmsSender
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Off until the user turns SMS on in settings; then hands bank SMS to the same door as pushes. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val parts = messages.mapNotNull { m -> m.displayOriginatingAddress?.let { it to (m.displayMessageBody ?: "") } }
        val millis = messages.firstOrNull()?.timestampMillis ?: System.currentTimeMillis()
        val time = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
        val bankTexts = joinSmsParts(parts).mapNotNull { (sender, text) -> bankBySmsSender(sender)?.let { it to text } }
        if (bankTexts.isEmpty()) return
        val app = context.applicationContext as App
        val pending = goAsync()
        app.repository.background.launch {
            try {
                for ((bank, text) in bankTexts) app.bankIntake.handle(bank, SpendSource.SMS, text, time)
            } finally {
                pending.finish()
            }
        }
    }
}
