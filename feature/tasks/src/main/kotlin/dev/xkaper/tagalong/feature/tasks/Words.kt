package dev.xkaper.tagalong.feature.tasks

import android.content.Context
import android.text.format.DateFormat
import dev.xkaper.tagalong.core.designsystem.Form
import dev.xkaper.tagalong.core.designsystem.R as D
import dev.xkaper.tagalong.core.tasks.*
import java.util.Calendar

/** Names, icons and one-line descriptions for everything a task can hold. */
val ActionCategory.title: Int get() = when (this) {
    ActionCategory.Sound -> R.string.cat_sound; ActionCategory.Screen -> R.string.cat_screen; ActionCategory.Connections -> R.string.cat_connections
    ActionCategory.Apps -> R.string.cat_apps; ActionCategory.Messages -> R.string.cat_messages; ActionCategory.Alarms -> R.string.cat_alarms
    ActionCategory.Media -> R.string.cat_media; ActionCategory.Web -> R.string.cat_web; ActionCategory.Logic -> R.string.cat_logic
}
val ActionCategory.icon: Int get() = when (this) {
    ActionCategory.Sound -> D.drawable.ic_volume_off; ActionCategory.Screen -> D.drawable.ic_light_mode; ActionCategory.Connections -> D.drawable.ic_wifi
    ActionCategory.Apps -> D.drawable.ic_rocket_launch; ActionCategory.Messages -> D.drawable.ic_call; ActionCategory.Alarms -> D.drawable.ic_alarm
    ActionCategory.Media -> D.drawable.ic_camera; ActionCategory.Web -> D.drawable.ic_web; ActionCategory.Logic -> D.drawable.ic_tune
}

class ActionLook(val title: Int, val icon: Int)

private val looks = mapOf(
    "dnd" to ActionLook(R.string.a_dnd, D.drawable.ic_do_not_disturb_on), "ringer" to ActionLook(R.string.a_ringer, D.drawable.ic_vibration), "ringer_switch" to ActionLook(R.string.a_ringer_switch, D.drawable.ic_vibration),
    "volume_media" to ActionLook(R.string.a_volume_media, D.drawable.ic_volume_up), "volume_ring" to ActionLook(R.string.a_volume_ring, D.drawable.ic_notifications), "volume_alarm" to ActionLook(R.string.a_volume_alarm, D.drawable.ic_alarm),
    "brightness" to ActionLook(R.string.a_brightness, D.drawable.ic_light_mode), "auto_brightness" to ActionLook(R.string.a_auto_brightness, D.drawable.ic_light_mode), "auto_rotate" to ActionLook(R.string.a_auto_rotate, D.drawable.ic_screen_rotation),
    "screen_timeout" to ActionLook(R.string.a_screen_timeout, D.drawable.ic_hourglass_empty), "flashlight" to ActionLook(R.string.a_flashlight, D.drawable.ic_flashlight_on),
    "wifi" to ActionLook(R.string.a_wifi, D.drawable.ic_wifi), "bluetooth" to ActionLook(R.string.a_bluetooth, D.drawable.ic_bluetooth), "hotspot" to ActionLook(R.string.a_hotspot, D.drawable.ic_wifi_tethering),
    "mobile_data" to ActionLook(R.string.a_mobile_data, D.drawable.ic_cell_tower), "airplane" to ActionLook(R.string.a_airplane, D.drawable.ic_airplanemode_active), "nfc" to ActionLook(R.string.a_nfc, D.drawable.ic_nfc),
    "location" to ActionLook(R.string.a_location, D.drawable.ic_location_on), "join_wifi" to ActionLook(R.string.a_join_wifi, D.drawable.ic_wifi),
    "open_app" to ActionLook(R.string.a_open_app, D.drawable.ic_rocket_launch), "open_link" to ActionLook(R.string.a_open_link, D.drawable.ic_link), "app_info" to ActionLook(R.string.a_app_info, D.drawable.ic_info),
    "share_text" to ActionLook(R.string.a_share_text, D.drawable.ic_share), "navigate" to ActionLook(R.string.a_navigate, D.drawable.ic_map),
    "dial" to ActionLook(R.string.a_dial, D.drawable.ic_call), "message" to ActionLook(R.string.a_message, D.drawable.ic_sms), "email" to ActionLook(R.string.a_email, D.drawable.ic_mail),
    "alarm" to ActionLook(R.string.a_alarm, D.drawable.ic_alarm), "timer" to ActionLook(R.string.a_timer, D.drawable.ic_timer), "show_alarms" to ActionLook(R.string.a_show_alarms, D.drawable.ic_schedule),
    "media_play_pause" to ActionLook(R.string.a_media_play_pause, D.drawable.ic_play_arrow),
    "media_play" to ActionLook(R.string.a_media_play, D.drawable.ic_play_arrow), "media_pause" to ActionLook(R.string.a_media_pause, D.drawable.ic_pause), "media_next" to ActionLook(R.string.a_media_next, D.drawable.ic_skip_next),
    "media_previous" to ActionLook(R.string.a_media_previous, D.drawable.ic_skip_previous), "camera" to ActionLook(R.string.a_camera, D.drawable.ic_photo_camera), "video" to ActionLook(R.string.a_video, D.drawable.ic_videocam),
    "webhook" to ActionLook(R.string.a_webhook, D.drawable.ic_web), "web_search" to ActionLook(R.string.a_web_search, D.drawable.ic_search),
)
val ActionSpec.look: ActionLook get() = looks.getValue(id)

val ActionRegistry.Logic.look: ActionLook get() = when (this) {
    ActionRegistry.Logic.IfTime -> ActionLook(R.string.l_time, D.drawable.ic_timer); ActionRegistry.Logic.IfDay -> ActionLook(R.string.l_day, D.drawable.ic_calendar_month)
    ActionRegistry.Logic.Wait -> ActionLook(R.string.l_wait, D.drawable.ic_hourglass_empty); ActionRegistry.Logic.Repeat -> ActionLook(R.string.l_repeat, D.drawable.ic_repeat)
}

val TaskLook.icon: Int get() = when (this) {
    TaskLook.Bolt -> D.drawable.ic_bolt; TaskLook.Moon -> D.drawable.ic_bedtime; TaskLook.Car -> D.drawable.ic_directions_car
    TaskLook.Work -> D.drawable.ic_work; TaskLook.Home -> D.drawable.ic_home; TaskLook.Star -> D.drawable.ic_star
}
val TaskLook.title: Int get() = when (this) {
    TaskLook.Bolt -> R.string.look_bolt; TaskLook.Moon -> R.string.look_moon; TaskLook.Car -> R.string.look_car; TaskLook.Work -> R.string.look_work; TaskLook.Home -> R.string.look_home; TaskLook.Star -> R.string.look_star
}
val TaskLook.form: Form get() = when (this) { TaskLook.Moon, TaskLook.Bolt -> Form.Everyday; TaskLook.Car -> Form.Featured; TaskLook.Work -> Form.Protect; TaskLook.Home -> Form.Moment; TaskLook.Star -> Form.Inspect }

val ParamSpec.label: Int get() = when (key) {
    "level" -> R.string.p_level; "mode" -> R.string.p_mode; "seconds" -> R.string.p_seconds; "ssid" -> R.string.p_ssid; "password" -> R.string.tasks_p_password; "package" -> R.string.p_app; "url" -> R.string.p_url
    "text" -> R.string.p_text; "place" -> R.string.p_place; "phone" -> R.string.p_phone; "to" -> R.string.p_to; "subject" -> R.string.p_subject; "time" -> R.string.p_time; "days" -> R.string.p_days
    "label" -> R.string.p_label; "minutes" -> R.string.p_minutes; "method" -> R.string.p_method; "body" -> R.string.p_body; "query" -> R.string.p_query; else -> R.string.p_state
}

fun clock(c: Context, minuteOfDay: Int): String = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, minuteOfDay / 60 % 24); set(Calendar.MINUTE, minuteOfDay % 60) }.let { DateFormat.getTimeFormat(c).format(it.time) }

fun daysText(c: Context, days: Collection<Int>): String {
    val names = c.resources.getStringArray(R.array.days_short)
    return when (days.toSet()) {
        setOf(1, 2, 3, 4, 5) -> c.getString(R.string.weekdays); setOf(6, 7) -> c.getString(R.string.weekends); (1..7).toSet() -> c.getString(R.string.every_day); emptySet<Int>() -> c.getString(R.string.no_day)
        else -> days.sorted().joinToString(", ") { names[it - 1] }
    }
}

fun choiceName(c: Context, value: String): String = when (value) { "sound" -> c.getString(R.string.c_sound); "vibrate" -> c.getString(R.string.c_vibrate); "silent" -> c.getString(R.string.c_silent); "ring_vibrate" -> c.getString(R.string.c_ring_vibrate); "ring_silent" -> c.getString(R.string.c_ring_silent); else -> value }

fun onOffName(c: Context, value: String): String = c.getString(when (value) { ActionRegistry.ON -> R.string.on; ActionRegistry.TOGGLE -> R.string.toggle; else -> R.string.off })

/** The settings of an action in one line. Passwords are only named, never shown. */
fun describe(c: Context, a: Step.Action): String {
    val spec = ActionRegistry[a.action] ?: return ""
    val p = a.params
    return spec.params.mapNotNull { s ->
        val v = p[s.key].orEmpty()
        when (s.kind) {
            ParamKind.OnOff -> onOffName(c, v)
            ParamKind.Percent -> "$v%"
            ParamKind.Time -> v.toIntOrNull()?.let { clock(c, it) }
            ParamKind.Days -> if (v.isEmpty()) c.getString(R.string.once) else daysText(c, v.map { it.digitToInt() })
            ParamKind.Minutes -> v.toIntOrNull()?.let { c.resources.getQuantityString(R.plurals.minutes, it, it) }
            ParamKind.Seconds -> v.toIntOrNull()?.let { c.resources.getQuantityString(R.plurals.seconds, it, it) }
            ParamKind.Choice -> choiceName(c, v)
            ParamKind.Secret -> null
            else -> v.trim().replace('\n', ' ').take(80).ifEmpty { if (s.required) c.getString(R.string.not_set) else null }
        }
    }.joinToString(", ")
}

fun conditionText(c: Context, k: Condition): String = when (k) {
    is Condition.TimeBetween -> if (k.until == 1440) c.getString(R.string.if_after, clock(c, k.from)) else if (k.from == 0) c.getString(R.string.if_before, clock(c, k.until)) else c.getString(R.string.if_between, clock(c, k.from), clock(c, k.until))
    is Condition.Days -> c.getString(R.string.if_days, daysText(c, k.days))
}
