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
        // Android allows a receiver only seconds; it is let go once every message is stored,
        // and a slow model call goes on without holding it.
        val pending = goAsync()
        val left = java.util.concurrent.atomic.AtomicInteger(bankTexts.size)
        val released = java.util.concurrent.atomic.AtomicBoolean(false)
        fun release() {
            if (released.compareAndSet(false, true)) pending.finish()
        }
        for ((bank, text) in bankTexts) {
            val done = java.util.concurrent.atomic.AtomicBoolean(false)
            // Counts this message once, whether it was stored or failed on the way.
            fun settle() {
                if (done.compareAndSet(false, true) && left.decrementAndGet() == 0) release()
            }
            app.repository.background.launch {
                try {
                    app.bankIntake.handle(bank, SpendSource.SMS, text, time, ::settle)
                } finally {
                    settle()
                }
            }
        }
    }
}
