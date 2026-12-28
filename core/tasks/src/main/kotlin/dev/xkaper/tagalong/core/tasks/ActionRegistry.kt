package dev.xkaper.tagalong.core.tasks

enum class ActionCategory { Sound, Screen, Connections, Apps, Messages, Alarms, Media, Web, Logic }

enum class ParamKind { OnOff, Percent, Time, Days, Minutes, Seconds, Text, LongText, Url, Phone, Email, App, Choice, Secret, WebMethod }

data class ParamSpec(val key: String, val kind: ParamKind, val default: String = "", val required: Boolean = true, val choices: List<String> = emptyList())

/** Switches that modern Android keeps away from ordinary apps. */
enum class SystemSwitch { Wifi, Bluetooth, Hotspot, MobileData, Airplane, Nfc, Location }

/** Something the user has to allow first. Asked for when the action is added, never earlier. */
enum class Need { DoNotDisturbAccess, ModifySettings }

data class ActionSpec(
    val id: String,
    val category: ActionCategory,
    val params: List<ParamSpec> = emptyList(),
    val switch: SystemSwitch? = null,
    val need: Need? = null,
    /** Hands over to another app or a system page, where the user finishes. */
    val opensSomething: Boolean = false,
)

/** The only list of actions. Counts and menus in the interface come from here. */
object ActionRegistry {
    /** The values of [ParamKind.OnOff]. Toggle switches to the opposite of what the phone has at that moment. */
    const val OFF = "0"
    const val ON = "1"
    const val TOGGLE = "2"

    private val onOff = ParamSpec("on", ParamKind.OnOff, ON)
    private fun percent(default: Int) = ParamSpec("level", ParamKind.Percent, default.toString())

    val all: List<ActionSpec> = listOf(
        ActionSpec("dnd", ActionCategory.Sound, listOf(onOff), need = Need.DoNotDisturbAccess),
        ActionSpec("ringer", ActionCategory.Sound, listOf(ParamSpec("mode", ParamKind.Choice, "vibrate", choices = listOf("sound", "vibrate", "silent"))), need = Need.DoNotDisturbAccess),
        // From ring to this and back.
        ActionSpec("ringer_switch", ActionCategory.Sound, listOf(ParamSpec("mode", ParamKind.Choice, "ring_vibrate", choices = listOf("ring_vibrate", "ring_silent"))), need = Need.DoNotDisturbAccess),
        ActionSpec("volume_media", ActionCategory.Sound, listOf(percent(50))),
        ActionSpec("volume_ring", ActionCategory.Sound, listOf(percent(50)), need = Need.DoNotDisturbAccess),
        ActionSpec("volume_alarm", ActionCategory.Sound, listOf(percent(70))),

        ActionSpec("brightness", ActionCategory.Screen, listOf(percent(10)), need = Need.ModifySettings),
        ActionSpec("auto_brightness", ActionCategory.Screen, listOf(onOff), need = Need.ModifySettings),
        ActionSpec("auto_rotate", ActionCategory.Screen, listOf(onOff), need = Need.ModifySettings),
        ActionSpec("screen_timeout", ActionCategory.Screen, listOf(ParamSpec("seconds", ParamKind.Seconds, "60")), need = Need.ModifySettings),
        ActionSpec("flashlight", ActionCategory.Screen, listOf(onOff)),

        ActionSpec("wifi", ActionCategory.Connections, listOf(onOff), SystemSwitch.Wifi),
        ActionSpec("bluetooth", ActionCategory.Connections, listOf(onOff), SystemSwitch.Bluetooth),
        ActionSpec("hotspot", ActionCategory.Connections, listOf(onOff), SystemSwitch.Hotspot),
        ActionSpec("mobile_data", ActionCategory.Connections, listOf(onOff), SystemSwitch.MobileData),
        ActionSpec("airplane", ActionCategory.Connections, listOf(onOff), SystemSwitch.Airplane),
        ActionSpec("nfc", ActionCategory.Connections, listOf(onOff), SystemSwitch.Nfc),
        ActionSpec("location", ActionCategory.Connections, listOf(onOff), SystemSwitch.Location),
        ActionSpec("join_wifi", ActionCategory.Connections, listOf(ParamSpec("ssid", ParamKind.Text), ParamSpec("password", ParamKind.Secret, required = false)), opensSomething = true),

        ActionSpec("open_app", ActionCategory.Apps, listOf(ParamSpec("package", ParamKind.App)), opensSomething = true),
        ActionSpec("open_link", ActionCategory.Apps, listOf(ParamSpec("url", ParamKind.Url)), opensSomething = true),
        ActionSpec("app_info", ActionCategory.Apps, listOf(ParamSpec("package", ParamKind.App)), opensSomething = true),
        ActionSpec("share_text", ActionCategory.Apps, listOf(ParamSpec("text", ParamKind.LongText)), opensSomething = true),
        ActionSpec("navigate", ActionCategory.Apps, listOf(ParamSpec("place", ParamKind.Text)), opensSomething = true),

        ActionSpec("dial", ActionCategory.Messages, listOf(ParamSpec("phone", ParamKind.Phone)), opensSomething = true),
        ActionSpec("message", ActionCategory.Messages, listOf(ParamSpec("phone", ParamKind.Phone), ParamSpec("text", ParamKind.LongText, required = false)), opensSomething = true),
        ActionSpec("email", ActionCategory.Messages, listOf(ParamSpec("to", ParamKind.Email), ParamSpec("subject", ParamKind.Text, required = false), ParamSpec("text", ParamKind.LongText, required = false)), opensSomething = true),

        ActionSpec("alarm", ActionCategory.Alarms, listOf(ParamSpec("time", ParamKind.Time, "405"), ParamSpec("days", ParamKind.Days, required = false), ParamSpec("label", ParamKind.Text, required = false))),
        ActionSpec("timer", ActionCategory.Alarms, listOf(ParamSpec("minutes", ParamKind.Minutes, "20"), ParamSpec("label", ParamKind.Text, required = false))),
        ActionSpec("show_alarms", ActionCategory.Alarms, opensSomething = true),

        ActionSpec("media_play_pause", ActionCategory.Media),
        ActionSpec("media_play", ActionCategory.Media),
        ActionSpec("media_pause", ActionCategory.Media),
        ActionSpec("media_next", ActionCategory.Media),
        ActionSpec("media_previous", ActionCategory.Media),
        ActionSpec("camera", ActionCategory.Media, opensSomething = true),
        ActionSpec("video", ActionCategory.Media, opensSomething = true),

        ActionSpec("webhook", ActionCategory.Web, listOf(ParamSpec("url", ParamKind.Url), ParamSpec("method", ParamKind.WebMethod, "POST", choices = listOf("POST", "PUT", "GET")), ParamSpec("body", ParamKind.LongText, required = false))),
        ActionSpec("web_search", ActionCategory.Web, listOf(ParamSpec("query", ParamKind.Text)), opensSomething = true),
    )

    private val byId = all.associateBy { it.id }
    operator fun get(id: String): ActionSpec? = byId[id]

    /** The four building blocks that are not actions: time, days, wait and repeat. */
    enum class Logic { IfTime, IfDay, Wait, Repeat }

    fun count(category: ActionCategory): Int = if (category == ActionCategory.Logic) Logic.entries.size else all.count { it.category == category }

    fun blank(spec: ActionSpec) = Step.Action(spec.id, spec.params.filter { it.default.isNotEmpty() }.associate { it.key to it.default })

    fun blank(logic: Logic): Step = when (logic) {
        Logic.IfTime -> Step.If(Condition.TimeBetween(21 * 60, 1440))
        Logic.IfDay -> Step.If(Condition.Days(setOf(1, 2, 3, 4, 5)))
        Logic.Wait -> Step.Wait(5)
        Logic.Repeat -> Step.Repeat(2)
    }

    /** Parameters that still need a sensible value. */
    fun problems(action: Step.Action): Set<String> {
        val spec = this[action.action] ?: return setOf("")
        return spec.params.filter { p ->
            val v = action.params[p.key].orEmpty()
            if (v.isBlank()) return@filter p.required
            when (p.kind) {
                ParamKind.OnOff -> v != OFF && v != ON && v != TOGGLE
                ParamKind.Percent -> v.toIntOrNull() !in 0..100
                ParamKind.Time -> v.toIntOrNull() !in 0..1439
                ParamKind.Days -> v.any { it !in '1'..'7' }
                ParamKind.Minutes -> v.toIntOrNull() !in 1..1440
                ParamKind.Seconds -> v.toIntOrNull() !in 5..1800
                ParamKind.Choice, ParamKind.WebMethod -> v !in p.choices
                ParamKind.Url -> !Regex("""https://[^\s/]+\S*""", RegexOption.IGNORE_CASE).matches(v)
                ParamKind.Phone -> !Regex("""\+?[0-9 ().\-*#]{2,}""").matches(v)
                ParamKind.Email -> !Regex("""[^@\s]+@[^@\s]+""").matches(v)
                ParamKind.App -> !Regex("""[a-zA-Z]\w*(\.[a-zA-Z]\w*)+""").matches(v)
                else -> false
            }
        }.map { it.key }.toSet()
    }
}
