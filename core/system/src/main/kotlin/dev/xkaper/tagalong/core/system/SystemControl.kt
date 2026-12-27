package dev.xkaper.tagalong.core.system

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.Build
import android.provider.Settings
import android.telephony.TelephonyManager
import dev.xkaper.tagalong.core.tasks.StepOutcome
import dev.xkaper.tagalong.core.tasks.SystemSwitch
import kotlinx.coroutines.delay

enum class ProviderKind { Standard, Shizuku, Root, Panel }

enum class ProviderStatus {
    /** Not part of this phone or this version of the app. */ Missing,
    /** Installed but not started. */ NotRunning,
    /** Waiting for the user to allow it. */ NeedsAccess,
    /** The user switched it off in Settings. */ TurnedOff,
    Ready,
}

/** Something that can flip a system switch directly. */
interface SwitchProvider {
    val kind: ProviderKind
    suspend fun status(): ProviderStatus
    fun supports(switch: SystemSwitch): Boolean
    /** Sends the command. True means it was accepted, not that it worked. [SystemControl] checks the real state. */
    suspend fun set(switch: SystemSwitch, on: Boolean): Boolean
    /** Asks the user for access, for providers that need it. */
    fun requestAccess() = Unit
}

/** Reads the real state of a switch. Null when this phone does not tell apps. */
fun interface SwitchReader { fun isOn(switch: SystemSwitch): Boolean? }

/** Opens the system page for a switch. False when the phone has none. */
fun interface PanelOpener { suspend fun open(switch: SystemSwitch): Boolean }

/**
 * Picks the best provider on this phone, checks that the setting really changed,
 * and opens the system page when it did not. It never reports success without a check.
 */
class SystemControl(providers: Collection<SwitchProvider>, private val reader: SwitchReader, private val panels: PanelOpener, private val waitMillis: Long = 6_000) {
    private val providers = providers.sortedBy { it.kind }

    private suspend fun ready(switch: SystemSwitch) = providers.filter { it.supports(switch) && it.status() == ProviderStatus.Ready }

    /** What the builder shows: automatic with this provider, or a panel. */
    suspend fun routeFor(switch: SystemSwitch): ProviderKind = ready(switch).firstOrNull()?.kind ?: ProviderKind.Panel

    suspend fun statuses(): Map<ProviderKind, ProviderStatus> = providers.associate { it.kind to it.status() }
    fun requestAccess(kind: ProviderKind) = providers.firstOrNull { it.kind == kind }?.requestAccess()
    fun state(switch: SystemSwitch) = reader.isOn(switch)

    suspend fun set(switch: SystemSwitch, on: Boolean): StepOutcome {
        if (reader.isOn(switch) == on) return StepOutcome.Done
        when (trySet(switch, on)) {
            true -> return StepOutcome.Done
            null -> return StepOutcome.Unconfirmed
            false -> Unit
        }
        return if (panels.open(switch)) StepOutcome.OpenedPage else StepOutcome.Failed()
    }

    /** Switches to the opposite. A phone that hides the state gets the system page, because a guess could be the wrong way round. */
    suspend fun toggle(switch: SystemSwitch): StepOutcome {
        val now = reader.isOn(switch) ?: return if (panels.open(switch)) StepOutcome.OpenedPage else StepOutcome.Failed()
        return set(switch, !now)
    }

    /** True: changed and checked. Null: sent, but this phone does not show the state. False: nothing worked. */
    private suspend fun trySet(switch: SystemSwitch, on: Boolean): Boolean? {
        for (p in ready(switch)) {
            if (!p.set(switch, on)) continue
            var waited = 0L
            while (true) {
                val state = reader.isOn(switch)
                if (state == on) return true
                if (waited >= waitMillis) { if (state == null) return null else break }
                delay(STEP); waited += STEP
            }
        }
        return false
    }

    enum class TestResult { Works, OnlyPanel, CannotTell }

    /** Flips the switch and puts it back. */
    suspend fun test(switch: SystemSwitch): TestResult {
        val before = reader.isOn(switch) ?: return if (ready(switch).isEmpty()) TestResult.OnlyPanel else TestResult.CannotTell
        val changed = trySet(switch, !before) == true
        val restored = !changed || trySet(switch, before) == true
        return if (changed && restored) TestResult.Works else TestResult.OnlyPanel
    }

    private companion object { const val STEP = 200L }
}

class AndroidSwitchReader(private val context: Context) : SwitchReader {
    override fun isOn(switch: SystemSwitch): Boolean? = runCatching {
        val resolver = context.contentResolver
        when (switch) {
            SystemSwitch.Wifi -> context.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled
            // Value 2 means "on during airplane mode".
            SystemSwitch.Bluetooth -> Settings.Global.getInt(resolver, Settings.Global.BLUETOOTH_ON) != 0
            SystemSwitch.Airplane -> Settings.Global.getInt(resolver, Settings.Global.AIRPLANE_MODE_ON) != 0
            SystemSwitch.Nfc -> NfcAdapter.getDefaultAdapter(context)?.isEnabled
            SystemSwitch.Location -> if (Build.VERSION.SDK_INT >= 28) context.getSystemService(LocationManager::class.java)?.isLocationEnabled
            else @Suppress("DEPRECATION") (Settings.Secure.getInt(resolver, Settings.Secure.LOCATION_MODE) != Settings.Secure.LOCATION_MODE_OFF)
            SystemSwitch.MobileData -> @Suppress("MissingPermission") context.getSystemService(TelephonyManager::class.java)?.takeIf { it.simState == TelephonyManager.SIM_STATE_READY }?.isDataEnabled
            SystemSwitch.Hotspot -> hotspot()
        }
    }.getOrNull()

    /**
     * Android has no public way to ask. It does leave a "sticky" message with the last state, which any app may read.
     * Phones that do not send it give null, and the app then says that it could not check.
     */
    private fun hotspot(): Boolean? {
        val filter = IntentFilter("android.net.wifi.WIFI_AP_STATE_CHANGED")
        val last = if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(null, filter, Context.RECEIVER_EXPORTED) else context.registerReceiver(null, filter)
        return when (last?.getIntExtra("wifi_state", -1)) { 13 -> true; 10, 11, 12 -> false; else -> null }
    }
}

/** Direct switches that old Android versions still allow ordinary apps to use. */
class LegacyProvider(private val context: Context) : SwitchProvider {
    override val kind = ProviderKind.Standard
    override suspend fun status() = ProviderStatus.Ready
    override fun supports(switch: SystemSwitch) = when (switch) {
        SystemSwitch.Wifi -> Build.VERSION.SDK_INT <= 28
        SystemSwitch.Bluetooth -> Build.VERSION.SDK_INT <= 30
        else -> false
    }

    @Suppress("DEPRECATION", "MissingPermission")
    override suspend fun set(switch: SystemSwitch, on: Boolean): Boolean = runCatching {
        when (switch) {
            SystemSwitch.Wifi -> context.applicationContext.getSystemService(WifiManager::class.java).setWifiEnabled(on)
            SystemSwitch.Bluetooth -> context.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter?.let { if (on) it.enable() else it.disable() } ?: false
            else -> false
        }
    }.getOrDefault(false)
}

class AndroidPanels(private val launcher: Launcher) : PanelOpener {
    override suspend fun open(switch: SystemSwitch) = intents(switch).any { launcher.start(Intent(it)) }

    private fun intents(switch: SystemSwitch): List<String> {
        val panels = Build.VERSION.SDK_INT >= 29
        return when (switch) {
            SystemSwitch.Wifi -> listOfNotNull(if (panels) Settings.Panel.ACTION_WIFI else null, Settings.ACTION_WIFI_SETTINGS)
            SystemSwitch.Bluetooth -> listOf(Settings.ACTION_BLUETOOTH_SETTINGS)
            SystemSwitch.Hotspot -> listOf("android.settings.TETHER_SETTINGS", Settings.ACTION_WIRELESS_SETTINGS)
            SystemSwitch.MobileData -> listOfNotNull(if (panels) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else null, Settings.ACTION_DATA_ROAMING_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS)
            SystemSwitch.Airplane -> listOf(Settings.ACTION_AIRPLANE_MODE_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS)
            SystemSwitch.Nfc -> listOfNotNull(if (panels) Settings.Panel.ACTION_NFC else null, Settings.ACTION_NFC_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS)
            SystemSwitch.Location -> listOf(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        }
    }
}
