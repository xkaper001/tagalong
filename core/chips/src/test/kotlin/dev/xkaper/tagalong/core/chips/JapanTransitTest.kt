package dev.xkaper.tagalong.core.chips

import dev.xkaper.tagalong.core.ndef.hexToBytesOrNull
import dev.xkaper.tagalong.core.ndef.toHex
import org.junit.Assert.*
import org.junit.Test

/** Entries here are built by hand from the documented layout. They are not from a real card. */
class JapanTransitTest {
    private fun entry(machine: Int, process: Int, y: Int, m: Int, d: Int, balance: Int) = ByteArray(16).also {
        val date = ((y - 2000) shl 9) or (m shl 5) or d
        it[0] = machine.toByte(); it[1] = process.toByte(); it[4] = (date shr 8).toByte(); it[5] = date.toByte()
        it[10] = balance.toByte(); it[11] = (balance shr 8).toByte()
    }

    @Test fun `balance and amounts`() {
        val card = JapanTransit.parse(listOf(entry(0x16, 1, 2026, 3, 14, 1450), entry(0x08, 2, 2026, 3, 13, 1700), entry(0xC8, 0x46, 2026, 3, 1, 700), ByteArray(16)))!!
        assertEquals(1450, card.balance)
        assertEquals(listOf(-250, 1000, null), card.entries.map { it.amount })
        assertEquals(listOf(JapanTransit.Kind.Ride, JapanTransit.Kind.TopUp, JapanTransit.Kind.Purchase), card.entries.map { it.kind })
        assertEquals(Triple(2026, 3, 14), card.entries[0].let { Triple(it.year, it.month, it.day) })
    }

    @Test fun `command and answer`() {
        val idm = "0102030405060708".hexToBytesOrNull()!!
        assertEquals("12060102030405060708010F090280008001", JapanTransit.readHistory(idm, 0, 2).toHex())
        val ok = "1D07010203040506070800".hexToBytesOrNull()!! + byteArrayOf(0, 1) + entry(0x16, 1, 2026, 1, 2, 500)
        assertEquals(500, JapanTransit.parse(JapanTransit.parseAnswer(ok)!!)!!.balance)
        assertNull(JapanTransit.parseAnswer("0C070102030405060708FFA6".hexToBytesOrNull()!!))
        assertNull(JapanTransit.parse(emptyList()))
    }
}
