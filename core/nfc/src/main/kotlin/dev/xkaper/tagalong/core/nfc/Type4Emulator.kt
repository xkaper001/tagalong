package dev.xkaper.tagalong.core.nfc

import dev.xkaper.tagalong.core.ndef.u

/**
 * Answers a reader like an NFC Forum Type 4 Tag, mapping version 2.0, read-only.
 * It holds records only. It never copies a serial number, payment, transit or access card.
 */
class Type4Emulator(message: ByteArray) {
    private val ndefFile = byteArrayOf((message.size shr 8).toByte(), message.size.toByte()) + message
    private val capabilityFile = byteArrayOf(
        0x00, 0x0F, 0x20, 0x00, 0xFF.toByte(), 0x00, 0xFF.toByte(),
        0x04, 0x06, 0xE1.toByte(), 0x04, (ndefFile.size shr 8).toByte(), ndefFile.size.toByte(), 0x00, 0xFF.toByte(),
    )
    private var appSelected = false
    private var file: ByteArray? = null

    init { require(message.size <= MAX_MESSAGE) }

    fun reset() { appSelected = false; file = null; finished = false }

    /** True after the reader fetched the last byte of the content. */
    var finished = false
        private set

    fun answer(apdu: ByteArray): ByteArray {
        if (apdu.size < 4 || apdu[0].u() != 0x00) return WRONG_CLASS
        val p1 = apdu[2].u(); val p2 = apdu[3].u()
        return when (apdu[1].u()) {
            0xA4 -> {
                val length = apdu.getOrNull(4)?.u() ?: return WRONG_LENGTH
                if (apdu.size < 5 + length) return WRONG_LENGTH
                val data = apdu.copyOfRange(5, 5 + length)
                if (p1 == 0x04) {
                    file = null
                    appSelected = data.contentEquals(AID)
                    if (appSelected) OK else NOT_FOUND
                } else if (p1 == 0x00 && appSelected && length == 2) {
                    file = when ((data[0].u() shl 8) or data[1].u()) { 0xE103 -> capabilityFile; 0xE104 -> ndefFile; else -> null }
                    if (file != null) OK else NOT_FOUND
                } else NOT_FOUND
            }
            0xB0 -> {
                val f = file ?: return NOT_ALLOWED
                val offset = (p1 shl 8) or p2
                val want = apdu.getOrNull(4)?.u()?.let { if (it == 0) 256 else it } ?: return WRONG_LENGTH
                if (offset > f.size) return WRONG_OFFSET
                val end = minOf(offset + want, f.size)
                if (f === ndefFile && end == f.size && end > 2) finished = true
                f.copyOfRange(offset, end) + OK
            }
            else -> UNKNOWN_COMMAND
        }
    }

    companion object {
        const val MAX_MESSAGE = 0x7000
        val AID = byteArrayOf(0xD2.toByte(), 0x76, 0, 0, 0x85.toByte(), 0x01, 0x01)
        private val OK = byteArrayOf(0x90.toByte(), 0x00)
        private val NOT_FOUND = byteArrayOf(0x6A, 0x82.toByte())
        private val NOT_ALLOWED = byteArrayOf(0x69, 0x86.toByte())
        private val WRONG_LENGTH = byteArrayOf(0x67, 0x00)
        private val WRONG_OFFSET = byteArrayOf(0x6B, 0x00)
        private val WRONG_CLASS = byteArrayOf(0x6E, 0x00)
        private val UNKNOWN_COMMAND = byteArrayOf(0x6D, 0x00)
    }
}
