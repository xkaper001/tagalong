package dev.xkaper.tagalong.core.system

import dev.xkaper.tagalong.core.tasks.StepOutcome
import dev.xkaper.tagalong.core.tasks.SystemSwitch
import dev.xkaper.tagalong.core.tasks.SystemSwitch.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class SystemControlTest {
    private val state = HashMap<SystemSwitch, Boolean?>().apply { put(Wifi, true) }
    private var panels = 0
    private inner class Fake(override val kind: ProviderKind, val works: Boolean, val ready: Boolean = true, val accepts: Boolean = true) : SwitchProvider {
        var calls = 0
        override suspend fun status() = if (ready) ProviderStatus.Ready else ProviderStatus.NotRunning
        override fun supports(switch: SystemSwitch) = true
        override suspend fun set(switch: SystemSwitch, on: Boolean): Boolean { calls++; if (works) state[switch] = on; return accepts }
    }
    private fun control(vararg p: SwitchProvider) = SystemControl(p.toList(), { state[it] }, { panels++; true }, 1000)

    @Test fun `done only when the state really changed`() = runTest {
        assertEquals(StepOutcome.Done, control(Fake(ProviderKind.Shizuku, true)).set(Wifi, false)); assertEquals(false, state[Wifi]); assertEquals(0, panels)
    }
    @Test fun `a command that lies falls back to the next provider, then to the panel`() = runTest {
        val root = Fake(ProviderKind.Root, true)
        assertEquals(StepOutcome.Done, control(root, Fake(ProviderKind.Shizuku, false)).set(Wifi, false)); assertEquals(1, root.calls)
        state[Wifi] = true
        assertEquals(StepOutcome.OpenedPage, control(Fake(ProviderKind.Shizuku, false)).set(Wifi, false)); assertEquals(1, panels)
    }
    @Test fun `unknown state is never called done`() = runTest { assertEquals(StepOutcome.Unconfirmed, control(Fake(ProviderKind.Shizuku, false)).set(Hotspot, true)) }
    @Test fun `without a provider the panel opens`() = runTest {
        val c = control(Fake(ProviderKind.Shizuku, true, ready = false))
        assertEquals(ProviderKind.Panel, c.routeFor(Wifi)); assertEquals(StepOutcome.OpenedPage, c.set(Wifi, false))
        assertEquals(SystemControl.TestResult.OnlyPanel, c.test(Wifi))
    }
    @Test fun `the test puts the switch back`() = runTest {
        assertEquals(SystemControl.TestResult.Works, control(Fake(ProviderKind.Shizuku, true)).test(Wifi)); assertEquals(true, state[Wifi])
    }
    @Test fun `nothing to do is done`() = runTest { val f = Fake(ProviderKind.Shizuku, true); assertEquals(StepOutcome.Done, control(f).set(Wifi, true)); assertEquals(0, f.calls) }
    @Test fun `toggle goes back and forth, and never guesses`() = runTest {
        val c = control(Fake(ProviderKind.Shizuku, true))
        for (now in listOf(false, true, false)) { assertEquals(StepOutcome.Done, c.toggle(Wifi)); assertEquals(now, state[Wifi]) }
        assertEquals(StepOutcome.OpenedPage, c.toggle(Hotspot)); assertEquals(null, state[Hotspot]); assertEquals(1, panels)
    }
}
