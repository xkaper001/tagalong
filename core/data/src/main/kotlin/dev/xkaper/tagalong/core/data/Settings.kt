package dev.xkaper.tagalong.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

enum class ThemeMode { Light, Dark, Phone }
enum class ScanMode { Read, ReadAndSave, Many }

data class AppSettings(
    val palette: String = "Fern", val theme: ThemeMode = ThemeMode.Phone,
    val buzz: Boolean = true, val sound: Boolean = false, val openLinks: Boolean = false, val keepScans: Boolean = true,
    val scanMode: ScanMode = ScanMode.Read,
    val webhookOn: Boolean = false, val webhookUrl: String = "", val webhookMethod: String = "POST",
    val lastBackup: Long? = null,
    /** Root is off until the user turns it on. */
    val useRoot: Boolean = false,
    /** The user does not want to hear about Live Updates again. */
    val liveHintSeen: Boolean = false,
    /** Best antenna spot the user confirmed, as fractions of the phone's back. */
    val antennaX: Float? = null, val antennaY: Float? = null,
)

class SettingsStore(private val store: DataStore<Preferences>) {
    val settings: Flow<AppSettings> = store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }.map(::read)

    suspend fun now() = settings.first()

    suspend fun update(change: (AppSettings) -> AppSettings) {
        store.edit { p ->
            val s = change(read(p))
            p[PALETTE] = s.palette; p[THEME] = s.theme.name; p[BUZZ] = s.buzz; p[SOUND] = s.sound; p[OPEN] = s.openLinks; p[KEEP] = s.keepScans
            p[MODE] = s.scanMode.name; p[HOOK_ON] = s.webhookOn; p[HOOK_URL] = s.webhookUrl; p[HOOK_METHOD] = s.webhookMethod; p[ROOT] = s.useRoot; p[LIVE_HINT] = s.liveHintSeen
            s.lastBackup?.let { p[BACKUP] = it }
            s.antennaX?.let { p[AX] = it } ?: p.remove(AX)
            s.antennaY?.let { p[AY] = it } ?: p.remove(AY)
        }
    }

    private fun read(p: Preferences): AppSettings {
        val d = AppSettings()
        return AppSettings(
            p[PALETTE] ?: d.palette, ThemeMode.entries.firstOrNull { it.name == p[THEME] } ?: d.theme, p[BUZZ] ?: d.buzz, p[SOUND] ?: d.sound, p[OPEN] ?: d.openLinks, p[KEEP] ?: d.keepScans,
            ScanMode.entries.firstOrNull { it.name == p[MODE] } ?: d.scanMode, p[HOOK_ON] ?: false, p[HOOK_URL].orEmpty(), p[HOOK_METHOD] ?: d.webhookMethod, p[BACKUP], p[ROOT] ?: false, p[LIVE_HINT] ?: false, p[AX], p[AY],
        )
    }

    private companion object {
        val PALETTE = stringPreferencesKey("palette"); val THEME = stringPreferencesKey("theme")
        val BUZZ = booleanPreferencesKey("buzz"); val SOUND = booleanPreferencesKey("sound")
        val OPEN = booleanPreferencesKey("open_links"); val KEEP = booleanPreferencesKey("keep_scans")
        val MODE = stringPreferencesKey("scan_mode"); val ROOT = booleanPreferencesKey("use_root"); val LIVE_HINT = booleanPreferencesKey("live_hint_seen")
        val HOOK_ON = booleanPreferencesKey("webhook_on"); val HOOK_URL = stringPreferencesKey("webhook_url"); val HOOK_METHOD = stringPreferencesKey("webhook_method")
        val BACKUP = longPreferencesKey("last_backup"); val AX = floatPreferencesKey("antenna_x"); val AY = floatPreferencesKey("antenna_y")
    }
}
