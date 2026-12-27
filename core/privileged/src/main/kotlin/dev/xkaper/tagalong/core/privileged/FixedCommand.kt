package dev.xkaper.tagalong.core.privileged

import android.os.Build
import dev.xkaper.tagalong.core.tasks.SystemSwitch
import java.util.concurrent.TimeUnit

/**
 * Every command this app can ever send through Shizuku or root. Tags, imports and typed text never reach this file.
 * Each entry lists the ways to do the same thing, newest first, because Android versions differ.
 */
enum class FixedCommand(val switch: SystemSwitch, val on: Boolean, vararg val ways: Way) {
    WifiOn(SystemSwitch.Wifi, true, Way(30, "cmd", "wifi", "set-wifi-enabled", "enabled"), Way(26, "svc", "wifi", "enable")),
    WifiOff(SystemSwitch.Wifi, false, Way(30, "cmd", "wifi", "set-wifi-enabled", "disabled"), Way(26, "svc", "wifi", "disable")),
    BluetoothOn(SystemSwitch.Bluetooth, true, Way(33, "cmd", "bluetooth_manager", "enable"), Way(26, "svc", "bluetooth", "enable")),
    BluetoothOff(SystemSwitch.Bluetooth, false, Way(33, "cmd", "bluetooth_manager", "disable"), Way(26, "svc", "bluetooth", "disable")),
    DataOn(SystemSwitch.MobileData, true, Way(26, "svc", "data", "enable")),
    DataOff(SystemSwitch.MobileData, false, Way(26, "svc", "data", "disable")),
    AirplaneOn(SystemSwitch.Airplane, true, Way(30, "cmd", "connectivity", "airplane-mode", "enable")),
    AirplaneOff(SystemSwitch.Airplane, false, Way(30, "cmd", "connectivity", "airplane-mode", "disable")),
    NfcOn(SystemSwitch.Nfc, true, Way(26, "svc", "nfc", "enable")),
    NfcOff(SystemSwitch.Nfc, false, Way(26, "svc", "nfc", "disable")),
    LocationOn(SystemSwitch.Location, true, Way(30, "cmd", "location", "set-location-enabled", "true"), Way(26, "settings", "put", "secure", "location_mode", "3")),
    LocationOff(SystemSwitch.Location, false, Way(30, "cmd", "location", "set-location-enabled", "false"), Way(26, "settings", "put", "secure", "location_mode", "0")),
    /** Hotspot has no shell command that uses the user's own hotspot name, so [Hotspot] calls Android's tethering service. */
    HotspotOn(SystemSwitch.Hotspot, true),
    HotspotOff(SystemSwitch.Hotspot, false);

    class Way(val minSdk: Int, vararg val words: String)

    fun waysFor(sdk: Int) = ways.filter { sdk >= it.minSdk }.map { it.words.toList() }

    companion object {
        fun of(switch: SystemSwitch, on: Boolean) = entries.first { it.switch == switch && it.on == on }
        fun byNumber(number: Int): FixedCommand? = entries.getOrNull(number)
        fun supports(switch: SystemSwitch, sdk: Int = Build.VERSION.SDK_INT) = if (switch == SystemSwitch.Hotspot) sdk >= 30 else of(switch, true).waysFor(sdk).isNotEmpty()

        /** Runs words as one process, without a shell in between. */
        internal fun exec(words: List<String>): Boolean = try {
            val process = ProcessBuilder(words).redirectErrorStream(true).start()
            process.outputStream.close()
            Thread { runCatching { process.inputStream.readBytes() } }.start()
            if (process.waitFor(8, TimeUnit.SECONDS)) process.exitValue() == 0 else { process.destroy(); false }
        } catch (_: Exception) { false }
    }
}
