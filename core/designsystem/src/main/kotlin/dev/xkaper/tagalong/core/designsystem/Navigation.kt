package dev.xkaper.tagalong.core.designsystem

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation3.runtime.NavKey
import dev.xkaper.tagalong.core.ndef.RecordType
import kotlinx.serialization.Serializable

/** Every place in the app. */
@Serializable
sealed interface Route : NavKey {
    @Serializable data object Scan : Route
    @Serializable data object Write : Route
    @Serializable data object Tasks : Route
    @Serializable data object Tools : Route
    @Serializable data object Library : Route

    /** The tag that was read last, or a saved one. */
    @Serializable data class Tag(val savedId: Long? = null, val historyId: Long? = null) : Route
    /** Reading, writing or any other work that waits for a tag. */
    @Serializable data object Touch : Route
    /** The record builder. */
    @Serializable data class Compose(val add: RecordType? = null) : Route
    @Serializable data object Memory : Route
    @Serializable data class TaskBuilder(val id: String? = null, val action: String? = null) : Route
    /** [source] is the id of an own task, a task as text (always asks first), or that text after "tap:" when it was just read from a tag.
     * [tap] tells one touch from the next, so that touching the same tag again runs its task again. */
    @Serializable data class RunTask(val source: String, val tap: Long = 0) : Route
    @Serializable data object Card : Route
    @Serializable data class EditCard(val id: Long? = null) : Route
    @Serializable data object Settings : Route
    @Serializable data object Advanced : Route
    @Serializable data object Backup : Route
    @Serializable data object Licenses : Route

    @Serializable data object Copy : Route
    @Serializable data object WriteMany : Route
    @Serializable data class Erase(val mode: Int = 0) : Route
    @Serializable data class Qr(val toTag: Boolean = false) : Route
    @Serializable data object QrCamera : Route
    @Serializable data object Compare : Route
    @Serializable data object ChipCheck : Route
    @Serializable data object TapCounter : Route
    @Serializable data object SaveDump : Route
    @Serializable data object Restore : Route
    @Serializable data object Transit : Route
    @Serializable data object Antenna : Route
    @Serializable data class Protect(val part: Int = 0) : Route
    @Serializable data object Keys : Route
    @Serializable data object Console : Route
    @Serializable data object LinkMirror : Route
    @Serializable data object Webhook : Route
    @Serializable data object EditBytes : Route
}

interface Navigator {
    fun open(route: Route)
    /** Swaps the current screen, so Back skips it. */
    fun replace(route: Route)
    fun back()
}

val LocalNavigator = staticCompositionLocalOf<Navigator> {
    object : Navigator { override fun open(route: Route) = Unit; override fun replace(route: Route) = Unit; override fun back() = Unit }
}
