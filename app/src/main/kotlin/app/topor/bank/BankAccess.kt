package app.topor.bank

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

/** One line from a notification: the long text when there is one, with the title in front unless it repeats the text. */
fun notificationText(title: CharSequence?, text: CharSequence?, bigText: CharSequence?): String {
    val body = (bigText?.takeIf { it.isNotBlank() } ?: text)?.toString()?.trim().orEmpty()
    val head = title?.toString()?.trim().orEmpty()
    return when {
        head.isEmpty() || body.startsWith(head) -> body
        body.isEmpty() -> head
        else -> "$head $body"
    }
}

/** Parts of long SMS arrive separately; glued together per sender, in the order they came. */
fun joinSmsParts(parts: List<Pair<String, String>>): Map<String, String> {
    val joined = LinkedHashMap<String, StringBuilder>()
    for ((sender, body) in parts) joined.getOrPut(sender) { StringBuilder() }.append(body)
    return joined.mapValues { it.value.toString().trim() }
}

/** Whether the app may read bank pushes and SMS, and where the user turns that on. */
object BankAccess {
    fun pushEnabled(context: Context): Boolean =
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    fun openPushSettings(context: Context) {
        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun smsComponent(context: Context) = ComponentName(context, SmsReceiver::class.java)

    fun smsEnabled(context: Context): Boolean =
        context.packageManager.getComponentEnabledSetting(smsComponent(context)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    fun setSmsEnabled(context: Context, on: Boolean) {
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        context.packageManager.setComponentEnabledSetting(smsComponent(context), state, PackageManager.DONT_KILL_APP)
    }

    /** The app's page in system settings, where "Allow restricted settings" lives on Android 13+. */
    fun openAppDetails(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
