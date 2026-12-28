package dev.xkaper.tagalong.core.system

import android.app.NotificationManager
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import dev.xkaper.tagalong.core.tasks.ActionRegistry
import dev.xkaper.tagalong.core.tasks.Need
import dev.xkaper.tagalong.core.tasks.Step
import dev.xkaper.tagalong.core.tasks.StepExecutor
import dev.xkaper.tagalong.core.tasks.StepOutcome
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar

/** Sends a web request for a task. True when the server said yes. */
fun interface WebAction { suspend fun send(url: String, method: String, body: String): Boolean }

/** Special access the user grants in system settings. */
class Permissions(private val context: Context) {
    fun has(need: Need): Boolean = when (need) {
        Need.DoNotDisturbAccess -> context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        Need.ModifySettings -> Settings.System.canWrite(context)
    }

    fun request(need: Need): Intent = when (need) {
        Need.DoNotDisturbAccess -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
        Need.ModifySettings -> Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.fromParts("package", context.packageName, null))
    }
}

/** Runs one action and reports what really happened. */
class AndroidStepExecutor(
    private val context: Context, private val control: SystemControl, private val permissions: Permissions, private val launcher: Launcher, private val web: WebAction,
) : StepExecutor {
    private val audio get() = context.getSystemService(AudioManager::class.java)

    override suspend fun run(action: Step.Action): StepOutcome {
        val spec = ActionRegistry[action.action] ?: return StepOutcome.Failed()
        if (ActionRegistry.problems(action).isNotEmpty()) return StepOutcome.Failed()
        spec.need?.let { if (!permissions.has(it)) return StepOutcome.NeedsPermission(it) }
        val p = action.params
        val toggle = p["on"] == ActionRegistry.TOGGLE
        /** What to switch to. [now] tells the state that a toggle turns around. */
        fun wanted(now: () -> Boolean) = if (toggle) !now() else p["on"] == ActionRegistry.ON
        fun level() = p["level"]?.toInt() ?: 0
        fun text(key: String) = p[key].orEmpty()
        spec.switch?.let { return if (toggle) control.toggle(it) else control.set(it, p["on"] == ActionRegistry.ON) }
        return try {
            when (action.action) {
                "dnd" -> doNotDisturb(wanted(::isQuiet))
                "ringer" -> ringer(when (p["mode"]) { "sound" -> AudioManager.RINGER_MODE_NORMAL; "silent" -> AudioManager.RINGER_MODE_SILENT; else -> AudioManager.RINGER_MODE_VIBRATE })
                "ringer_switch" -> ringer(when { audio.ringerMode != AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_NORMAL; p["mode"] == "ring_silent" -> AudioManager.RINGER_MODE_SILENT; else -> AudioManager.RINGER_MODE_VIBRATE })
                "volume_media" -> volume(AudioManager.STREAM_MUSIC, level())
                "volume_ring" -> volume(AudioManager.STREAM_RING, level())
                "volume_alarm" -> volume(AudioManager.STREAM_ALARM, level())
                "brightness" -> {
                    system(Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                    system(Settings.System.SCREEN_BRIGHTNESS, (level() * 255 / 100).coerceAtLeast(1))
                }
                "auto_brightness" -> system(Settings.System.SCREEN_BRIGHTNESS_MODE, if (wanted { isSet(Settings.System.SCREEN_BRIGHTNESS_MODE) }) 1 else 0)
                "auto_rotate" -> system(Settings.System.ACCELEROMETER_ROTATION, if (wanted { isSet(Settings.System.ACCELEROMETER_ROTATION) }) 1 else 0)
                "screen_timeout" -> system(Settings.System.SCREEN_OFF_TIMEOUT, text("seconds").toInt() * 1000)
                "flashlight" -> flashlight(if (toggle) null else p["on"] == ActionRegistry.ON)
                "join_wifi" -> joinWifi(text("ssid"), text("password"))
                "open_app" -> open(context.packageManager.getLaunchIntentForPackage(text("package")) ?: Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${text("package")}")))
                "app_info" -> open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", text("package"), null)))
                "open_link" -> open(Intent(Intent.ACTION_VIEW, Uri.parse(text("url"))).addCategory(Intent.CATEGORY_BROWSABLE))
                "share_text" -> open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text("text")), null))
                "navigate" -> open(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(text("place")))))
                "dial" -> open(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", text("phone"), null)))
                "message" -> open(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", text("phone"), null)).putExtra("sms_body", text("text")))
                "email" -> open(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(text("to"), "@") + "?subject=" + Uri.encode(text("subject")) + "&body=" + Uri.encode(text("text")))))
                "alarm" -> clock(
                    Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, text("time").toInt() / 60).putExtra(AlarmClock.EXTRA_MINUTES, text("time").toInt() % 60)
                        .putExtra(AlarmClock.EXTRA_MESSAGE, text("label")).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                        .apply { if (text("days").isNotEmpty()) putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, ArrayList(text("days").map { calendarDay(it.digitToInt()) })) },
                )
                "timer" -> clock(
                    Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, text("minutes").toInt() * 60)
                        .putExtra(AlarmClock.EXTRA_MESSAGE, text("label")).putExtra(AlarmClock.EXTRA_SKIP_UI, true),
                )
                "show_alarms" -> open(Intent(AlarmClock.ACTION_SHOW_ALARMS))
                "media_play_pause" -> audio.isMusicActive.let { was -> media(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) { audio.isMusicActive != was } }
                "media_play" -> media(KeyEvent.KEYCODE_MEDIA_PLAY) { audio.isMusicActive }
                "media_pause" -> media(KeyEvent.KEYCODE_MEDIA_PAUSE) { !audio.isMusicActive }
                "media_next" -> media(KeyEvent.KEYCODE_MEDIA_NEXT, null)
                "media_previous" -> media(KeyEvent.KEYCODE_MEDIA_PREVIOUS, null)
                "camera" -> open(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
                "video" -> open(Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA))
                "webhook" -> if (web.send(text("url"), text("method"), text("body"))) StepOutcome.Done else StepOutcome.Failed()
                "web_search" -> open(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, text("query")))
                else -> StepOutcome.Failed()
            }
        } catch (_: SecurityException) { StepOutcome.Failed() } catch (_: IllegalArgumentException) { StepOutcome.Failed() }
    }

    private suspend fun open(intent: Intent): StepOutcome = if (launcher.start(intent)) StepOutcome.OpenedPage else StepOutcome.Failed()

    /** The clock app sets it without a screen, but it does not report back. */
    private suspend fun clock(intent: Intent): StepOutcome = if (launcher.start(intent)) StepOutcome.Unconfirmed else StepOutcome.Failed()

    private suspend fun checked(test: () -> Boolean): StepOutcome {
        repeat(15) { if (test()) return StepOutcome.Done; delay(100) }
        return StepOutcome.Failed()
    }

    private fun isQuiet() = context.getSystemService(NotificationManager::class.java).currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
    private fun isSet(name: String) = Settings.System.getInt(context.contentResolver, name, 0) == 1

    private suspend fun doNotDisturb(on: Boolean): StepOutcome {
        val n = context.getSystemService(NotificationManager::class.java)
        n.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
        // From Android 15 an app can only end its own Do Not Disturb, not one the user started.
        val result = checked { isQuiet() == on }
        return if (result == StepOutcome.Done) result else open(Intent("android.settings.ZEN_MODE_SETTINGS"))
    }

    private suspend fun ringer(mode: Int): StepOutcome {
        audio.ringerMode = mode
        return checked { audio.ringerMode == mode }
    }

    private suspend fun volume(stream: Int, percent: Int): StepOutcome {
        val min = if (Build.VERSION.SDK_INT >= 28) audio.getStreamMinVolume(stream) else 0
        val target = (min + (audio.getStreamMaxVolume(stream) - min) * percent / 100f + 0.5f).toInt()
        audio.setStreamVolume(stream, target, 0)
        return checked { audio.getStreamVolume(stream) == target }
    }

    private suspend fun system(name: String, value: Int): StepOutcome {
        Settings.System.putInt(context.contentResolver, name, value)
        return checked { Settings.System.getInt(context.contentResolver, name, -1) == value }
    }

    /** Null for [on] toggles. */
    private suspend fun flashlight(on: Boolean?): StepOutcome {
        val cameras = context.getSystemService(CameraManager::class.java)
        val id = cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: return StepOutcome.Failed()
        // Android reports the current state as soon as the callback is registered.
        val state = MutableStateFlow<Boolean?>(null)
        val callback = object : CameraManager.TorchCallback() { override fun onTorchModeChanged(camera: String, enabled: Boolean) { if (camera == id) state.value = enabled } }
        cameras.registerTorchCallback(callback, Handler(Looper.getMainLooper()))
        return try {
            val wanted = on ?: !(withTimeoutOrNull(2000) { state.filterNotNull().first() } ?: return StepOutcome.Failed())
            cameras.setTorchMode(id, wanted)
            if (withTimeoutOrNull(2000) { state.first { it == wanted } } != null) StepOutcome.Done else StepOutcome.Failed()
        } catch (_: android.hardware.camera2.CameraAccessException) { StepOutcome.Failed() } finally { cameras.unregisterTorchCallback(callback) }
    }

    private suspend fun media(key: Int, test: (() -> Boolean)?): StepOutcome {
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        if (test == null) return StepOutcome.Unconfirmed
        return if (checked(test) == StepOutcome.Done) StepOutcome.Done else StepOutcome.Unconfirmed
    }

    /** Asks Android to add a network. The user always confirms on Android 10 and later. */
    suspend fun joinWifi(ssid: String, password: String): StepOutcome {
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java) ?: return StepOutcome.Failed()
        if (Build.VERSION.SDK_INT >= 29) {
            val suggestion = WifiNetworkSuggestion.Builder().setSsid(ssid).apply { if (password.isNotEmpty()) setWpa2Passphrase(password) }.build()
            if (Build.VERSION.SDK_INT >= 30) return open(Intent(Settings.ACTION_WIFI_ADD_NETWORKS).putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(suggestion)))
            return if (wifi.addNetworkSuggestions(listOf(suggestion)) in setOf(WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS, WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_DUPLICATE)) StepOutcome.Unconfirmed else StepOutcome.Failed()
        }
        return joinOld(wifi, ssid, password)
    }

    @Suppress("DEPRECATION")
    private fun joinOld(wifi: WifiManager, ssid: String, password: String): StepOutcome {
        val config = android.net.wifi.WifiConfiguration().apply {
            SSID = "\"$ssid\""
            if (password.isEmpty()) allowedKeyManagement.set(android.net.wifi.WifiConfiguration.KeyMgmt.NONE) else preSharedKey = "\"$password\""
        }
        val id = wifi.addNetwork(config)
        return if (id != -1 && wifi.enableNetwork(id, true)) StepOutcome.Unconfirmed else StepOutcome.Failed()
    }

    private fun calendarDay(isoDay: Int) = if (isoDay == 7) Calendar.SUNDAY else isoDay + 1
}
