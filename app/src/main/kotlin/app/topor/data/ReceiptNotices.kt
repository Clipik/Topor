package app.topor.data

import android.Manifest
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import app.topor.MainActivity
import app.topor.R

/** What the notification shade says about receipts: one being read, and how it ended while the app was away. */
object ReceiptNotices {
    private const val READING = "receipt_reading"
    private const val DONE = "receipt_done"

    /** Shown while the receipt is read; it is what keeps Android from pausing the work. */
    fun reading(context: Context): Notification =
        builder(context, READING, "Распознавание чека", NotificationManager.IMPORTANCE_LOW)
            .setContentTitle("Распознаю чек…")
            .setOngoing(true)
            .build()

    /** Tells how it ended, unless the app is on screen and shows it itself. */
    fun finished(context: Context, id: Long, title: String, text: String) {
        if (!allowed(context) || onScreen()) return
        val n = builder(context, DONE, "Готовые чеки", NotificationManager.IMPORTANCE_DEFAULT)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .build()
        manager(context).notify(DONE, id.toInt(), n)
    }

    /** The receipt is open or gone: nothing left to tell. */
    fun clear(context: Context, id: Long) = manager(context).cancel(DONE, id.toInt())

    fun allowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun onScreen(): Boolean {
        val state = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(state)
        return state.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    private fun builder(context: Context, channel: String, name: String, importance: Int): Notification.Builder {
        manager(context).createNotificationChannel(NotificationChannel(channel, name, importance))
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(context, channel).setSmallIcon(R.drawable.ic_receipt).setContentIntent(open)
    }
}
