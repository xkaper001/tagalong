package dev.xkaper.tagalong.core.system

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

/**
 * The switch that lets a task show in the status bar while it runs. Android 16 calls it Live Updates.
 * OnePlus and OPPO call it Live Alerts and keep it off for every app until the user turns it on.
 */
object LiveUpdates {
    /** Null on phones without them. */
    fun isOn(context: Context): Boolean? = if (Build.VERSION.SDK_INT < 36) null else NotificationManagerCompat.from(context).canPostPromotedNotifications()

    /** Opens the switch, or the app's notification page on phones that hide it. */
    fun openPage(context: Context) {
        val page = if (Build.VERSION.SDK_INT >= 36) runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) } else null
        if (page?.isSuccess != true) runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
    }
}
