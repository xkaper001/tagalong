package dev.xkaper.tagalong.core.nfc

import android.nfc.cardemulation.HostApduService
import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow

/** What the phone shares while "Be the tag" is on. Kept in memory, so sharing ends with the app. */
object SharedTag {
    @Volatile var emulator: Type4Emulator? = null
    /** Goes up each time another phone has read everything. */
    val reads = MutableStateFlow(0)
}

class TagHostService : HostApduService() {
    private var counted = false

    override fun processCommandApdu(commandApdu: ByteArray, extras: Bundle?): ByteArray {
        val emulator = SharedTag.emulator ?: return byteArrayOf(0x6A, 0x82.toByte())
        val answer = emulator.answer(commandApdu)
        if (emulator.finished && !counted) { counted = true; SharedTag.reads.value++ }
        return answer
    }

    override fun onDeactivated(reason: Int) { counted = false; SharedTag.emulator?.reset() }
}
