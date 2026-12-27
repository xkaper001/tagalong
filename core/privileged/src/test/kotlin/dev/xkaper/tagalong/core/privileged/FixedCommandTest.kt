package dev.xkaper.tagalong.core.privileged

import dev.xkaper.tagalong.core.tasks.SystemSwitch
import org.junit.Assert.*
import org.junit.Test

class FixedCommandTest {
    @Test fun `every switch has an on and an off command made of plain words`() {
        for (s in SystemSwitch.entries) for (on in listOf(true, false)) {
            val c = FixedCommand.of(s, on)
            if (s != SystemSwitch.Hotspot) assertTrue(c.waysFor(36).isNotEmpty())
            c.ways.forEach { w -> w.words.forEach { assertTrue(it, Regex("[a-z0-9_-]+").matches(it)) } }
        }
        assertFalse(FixedCommand.supports(SystemSwitch.Airplane, 28)); assertTrue(FixedCommand.supports(SystemSwitch.Wifi, 26)); assertFalse(FixedCommand.supports(SystemSwitch.Hotspot, 29))
    }
    @Test fun `unknown numbers do nothing`() { assertNull(FixedCommand.byNumber(-1)); assertNull(FixedCommand.byNumber(999)) }
}
