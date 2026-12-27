package dev.xkaper.tagalong.core.chips

import dev.xkaper.tagalong.core.ndef.u

/**
 * Japan's shared transit cards (Suica, PASMO, ICOCA and others) keep their last trips readable without a key.
 *
 * Layout source: Metrodroid, transit/suica/SuicaTrip.kt and SuicaUtil.kt
 * (https://github.com/metrodroid/metrodroid). System code 0003, service 090F, 16 bytes per entry:
 * byte 0 machine, byte 1 what happened, bytes 4 and 5 date, bytes 10 and 11 balance in yen, low byte first.
 */
object JapanTransit {
    const val SYSTEM_CODE = 0x0003
    const val HISTORY_SERVICE = 0x090F

    enum class Kind { Ride, Bus, Purchase, TopUp }

    /** [amount] is null for the oldest entry, because the card stores balances and not fares. */
    data class Entry(val kind: Kind, val year: Int, val month: Int, val day: Int, val balance: Int, val amount: Int?)
    data class Card(val balance: Int, val entries: List<Entry>)

    /** FeliCa "Read Without Encryption" for [count] history blocks, starting at [first]. */
    fun readHistory(idm: ByteArray, first: Int, count: Int): ByteArray {
        require(idm.size == 8 && count in 1..8)
        val body = byteArrayOf(0x06) + idm + byteArrayOf(1, HISTORY_SERVICE.toByte(), (HISTORY_SERVICE shr 8).toByte(), count.toByte()) +
            ByteArray(count * 2) { if (it % 2 == 0) 0x80.toByte() else (first + it / 2).toByte() }
        return byteArrayOf((body.size + 1).toByte()) + body
    }

    /** Blocks from an answer, or null when the card refused. */
    fun parseAnswer(answer: ByteArray): List<ByteArray>? {
        if (answer.size < 13 || answer[1].u() != 0x07 || answer[10].u() != 0 || answer[11].u() != 0) return null
        val count = answer[12].u()
        if (answer.size < 13 + count * 16) return null
        return List(count) { answer.copyOfRange(13 + it * 16, 29 + it * 16) }
    }

    /** [blocks] are newest first, as the card returns them. */
    fun parse(blocks: List<ByteArray>): Card? {
        val used = blocks.filter { b -> b.size == 16 && (b[4].u() or b[5].u()) != 0 }
        if (used.isEmpty()) return null
        fun balance(b: ByteArray) = b[10].u() or (b[11].u() shl 8)
        val entries = used.mapIndexed { i, b ->
            val date = (b[4].u() shl 8) or b[5].u()
            val machine = b[0].u()
            val process = b[1].u()
            val amount = used.getOrNull(i + 1)?.let { balance(b) - balance(it) }
            val kind = when {
                machine == 0xC7 || machine == 0xC8 -> Kind.Purchase
                process == 0x02 || (amount ?: 0) > 0 -> Kind.TopUp
                machine == 0x05 -> Kind.Bus
                else -> Kind.Ride
            }
            Entry(kind, 2000 + (date shr 9), (date shr 5) and 0x0F, date and 0x1F, balance(b), amount)
        }
        return Card(entries.first().balance, entries)
    }
}
