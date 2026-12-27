package dev.xkaper.tagalong.core.privileged

import android.os.Build
import kotlin.system.exitProcess

/** Lives in the process Shizuku starts for us. */
class SwitchService : ISwitchService.Stub() {
    override fun destroy() { exitProcess(0) }

    override fun run(command: Int): Boolean {
        val fixed = FixedCommand.byNumber(command) ?: return false
        if (fixed == FixedCommand.HotspotOn || fixed == FixedCommand.HotspotOff) return Hotspot.set(fixed.on)
        return fixed.waysFor(Build.VERSION.SDK_INT).any(FixedCommand::exec)
    }
}
