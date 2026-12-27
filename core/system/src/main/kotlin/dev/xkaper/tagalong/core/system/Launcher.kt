package dev.xkaper.tagalong.core.system

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/**
 * Opens other apps and system pages. Android blocks that while this app is in the background,
 * so a task waits here until the user comes back instead of failing quietly.
 */
class Launcher(private val context: Context) {
    val foreground = MutableStateFlow(false)

    suspend fun start(intent: Intent): Boolean {
        foreground.first { it }
        return startNow(intent)
    }

    fun startNow(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }
}
