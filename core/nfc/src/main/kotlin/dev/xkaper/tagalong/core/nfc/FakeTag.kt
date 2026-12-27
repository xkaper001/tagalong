package dev.xkaper.tagalong.core.nfc

import dev.xkaper.tagalong.core.chips.*
import dev.xkaper.tagalong.core.ndef.NdefCodec
import dev.xkaper.tagalong.core.ndef.Tlv
import dev.xkaper.tagalong.core.ndef.u
import kotlinx.coroutines.delay

/**
 * Simulates a Type 2 chip byte by byte, following the NXP data sheets: one-way lock bits, password checks,
 * the tap counter and mirroring. Lets every screen and every test run without a real tag.
 */
class FakeTag(val chip: ChipModel, val uid: ByteArray, content: ByteArray? = null, val signature: ByteArray = ByteArray(32)) {
    private val layout = requireNotNull(chip.layout)
    private val otherMaker = chip.original != chip
    val memory = ByteArray(layout.totalBytes)
    var counter = 0
    var failedTries = 0
    /** Flips a byte in everything written to user memory, like a worn out chip. */
    var corruptsWrites = false
    /** Null when Android cannot lock this tag, otherwise whether it did. */
    var lockedByAndroid: Boolean? = null
    private var countedThisTap = false
    private var loggedIn = false
    private var configLockActive = false

    init {
        val (bcc0, bcc1) = ChipIdentifier.checkBytes(uid)
        uid.copyInto(memory, 0, 0, 3); memory[3] = bcc0
        uid.copyInto(memory, 4, 3, 7); memory[8] = bcc1
        memory[9] = 0x48
        if (content != null) {
            content.copyInto(memory, 12, 12, minOf(content.size, (layout.lastUserPage + 1) * 4))
        } else {
            TagOperations.capabilityContainer(chip).copyInto(memory, 12)
            byteArrayOf(3, 0, 0xFE.toByte()).copyInto(memory, 16)
        }
        layout.dynamicLockPage?.let { memory[it * 4 + 3] = 0xBD.toByte() }
        memory[layout.cfg0 * 4] = 0x04
        memory[layout.cfg0 * 4 + 3] = 0xFF.toByte()
        for (i in 0..3) memory[layout.passwordPage * 4 + i] = 0xFF.toByte()
    }

    /** Power on, as when a tag enters the field. */
    fun powerUp() { countedThisTap = false; reselect() }
    fun reselect() { loggedIn = false; configLockActive = access and ChipConfig.CFGLCK != 0 }

    private val access get() = memory[layout.cfg1 * 4].u()
    private val auth0 get() = memory[layout.cfg0 * 4 + 3].u()
    private fun hidden(page: Int) = access and ChipConfig.PROT != 0 && page >= auth0 && !loggedIn

    /** Returns null for a refusal. */
    fun answer(c: ByteArray): ByteArray? {
        val first = c.firstOrNull()?.u() ?: return null
        return when (first) {
            0x60 -> if (c.size == 1) version() else null
            0x30 -> if (c.size == 2) readFour(c[1].u()) else null
            0x3A -> if (c.size == 3) fastRead(c[1].u(), c[2].u()) else null
            0xA2 -> if (c.size == 6) write(c[1].u(), c.copyOfRange(2, 6)) else null
            0x39 -> if (c.size == 2 && c[1].u() == 2 && chip.hasTapCounter && access and ChipConfig.NFC_CNT_EN != 0 && (access and 0x08 == 0 || loggedIn))
                byteArrayOf(counter.toByte(), (counter shr 8).toByte(), (counter shr 16).toByte()) else null
            // Compatible chips do answer, with 32 empty bytes.
            0x3C -> if (c.size == 2 && (chip.hasSignature || otherMaker)) signature else null
            0x1B -> if (c.size == 5) login(c.copyOfRange(1, 5)) else null
            else -> null
        }
    }

    private fun version(): ByteArray {
        val (type, size) = when (chip.original) {
            ChipModel.Ntag210 -> 4 to 0x0B; ChipModel.Ntag212 -> 4 to 0x0E; ChipModel.Ntag213 -> 4 to 0x0F
            ChipModel.Ntag215 -> 4 to 0x11; ChipModel.Ntag216 -> 4 to 0x13; ChipModel.UltralightEv1Small -> 3 to 0x0B; else -> 3 to 0x0E
        }
        return byteArrayOf(0, if (otherMaker) 0x53 else 4, type.toByte(), 2, 1, 0, size.toByte(), 3)
    }

    private fun visible(): ByteArray = memory.copyOf().also { m ->
        for (p in listOf(layout.passwordPage, layout.packPage)) m.fill(0, p * 4, p * 4 + 4)
        val mode = m[layout.cfg0 * 4].u()
        val mirror = Mirror.entries.first { it.code == mode shr 6 }
        val start = m[layout.cfg0 * 4 + 2].u() * 4 + ((mode shr 4) and 3)
        if (chip.hasTapCounter && mirror != Mirror.None && start >= 16 && start + mirror.length <= (layout.lastUserPage + 1) * 4)
            MirrorPlan.preview(mirror, uid, counter).encodeToByteArray().copyInto(m, start)
    }

    private fun count() {
        if (!countedThisTap && access and ChipConfig.NFC_CNT_EN != 0) counter = minOf(counter + 1, 0xFFFFFF)
        countedThisTap = true
    }

    private fun readFour(page: Int): ByteArray? {
        if (page >= layout.totalPages || hidden(page)) return null
        count()
        val end = if (access and ChipConfig.PROT != 0 && !loggedIn) minOf(auth0, layout.totalPages) else layout.totalPages
        val m = visible()
        return ByteArray(16) { m[((page + it / 4) % end) * 4 + it % 4] }
    }

    private fun fastRead(start: Int, end: Int): ByteArray? {
        if (end < start || end >= layout.totalPages || hidden(end)) return null
        count()
        return visible().copyOfRange(start * 4, end * 4 + 4)
    }

    private fun write(page: Int, data: ByteArray): ByteArray? {
        if (page !in 2 until layout.totalPages || (page >= auth0 && !loggedIn) || isLocked(page)) return null
        if (configLockActive && (page == layout.cfg0 || page == layout.cfg1)) return null
        val at = page * 4
        when (page) {
            2 -> for (i in 2..3) memory[at + i] = (memory[at + i].u() or data[i].u()).toByte()
            3 -> for (i in 0..3) memory[at + i] = (memory[at + i].u() or data[i].u()).toByte()
            layout.dynamicLockPage -> for (i in 0..2) memory[at + i] = (memory[at + i].u() or data[i].u()).toByte()
            else -> { data.copyInto(memory, at); if (corruptsWrites && page in 4..layout.lastUserPage) memory[at + 3]++ }
        }
        return ACK
    }

    private fun isLocked(page: Int): Boolean {
        if (page in 3..15) {
            val bits = memory[10].u() or (memory[11].u() shl 8)
            return bits and (1 shl page) != 0
        }
        val lockPage = layout.dynamicLockPage ?: return false
        if (page !in 16..layout.lastUserPage) return false
        val perBit = if (layout.totalPages > 45) 16 else 2
        val bits = memory[lockPage * 4].u() or (memory[lockPage * 4 + 1].u() shl 8)
        return bits and (1 shl ((page - 16) / perBit)) != 0
    }

    private fun login(password: ByteArray): ByteArray? {
        val limit = access and ChipConfig.AUTHLIM
        if (limit != 0 && failedTries >= limit) return null
        val at = layout.passwordPage * 4
        if (!password.contentEquals(memory.copyOfRange(at, at + 4))) { failedTries++; return null }
        failedTries = 0; loggedIn = true
        return memory.copyOfRange(at + 4, at + 6)
    }

    private companion object { val ACK = byteArrayOf(0x0A) }
}

/** How much of a simulated tag shows. The last two leave only Android's own record access, with its flaw. */
enum class FakeLook {
    /** The chip says what it is, so the app uses its page map. */
    Named,
    /** A Type 2 tag that does not answer the version question. Plain reading still works. */
    Unnamed,
    /** A tag of another type, which knows none of the page commands. */
    OtherType,
}

/**
 * Android's record access as seen on a phone: every read asks for as many bytes as the message had when the tag was found.
 * After a write that changed the size it returns nothing, a cut message or the new one with old bytes behind it.
 */
private class FakeNdef(private val tag: FakeTag, private val step: suspend () -> Unit) : NdefAccess {
    private val layout = tag.chip.layout!!
    private val user get() = tag.memory.copyOfRange(16, (layout.lastUserPage + 1) * 4)
    override val maxSize = layout.userBytes
    override val writable = true
    override val canLock = tag.lockedByAndroid != null
    override val formatted = tag.memory[12].u() == 0xE1
    override val foundSize = Tlv.find(user)?.message?.size?.takeIf { it > 0 }

    override suspend fun read(): ByteArray? {
        step()
        val start = Tlv.find(user)?.messageOffset ?: return null
        val bytes = user.copyOfRange(start, minOf(start + (foundSize ?: return null), user.size))
        NdefCodec.parse(bytes)
        return bytes
    }

    override suspend fun write(message: ByteArray) {
        step()
        Tlv.wrap(message, Tlv.keepablePrefix(user)).also { if (tag.corruptsWrites) it[it.size - 2]++ }.copyInto(tag.memory, 16)
    }

    override suspend fun lock() { step(); if (!canLock) throw TagProblemException(Problem.Unsupported); tag.lockedByAndroid = true }
}

/** One simulated touch. [loseAfter] pulls the tag away after that many commands. */
class FakeTagSession(
    private val tag: FakeTag, private val loseAfter: Int = Int.MAX_VALUE, private val delayMs: Long = 0,
    override val maxTransceive: Int = 253, private val look: FakeLook = FakeLook.Named,
) : TagSession {
    private var commands = 0
    private var asleep = false

    init { tag.powerUp() }

    override val identity = if (look == FakeLook.OtherType) TagIdentity(tag.uid, setOf(Tech.NfcA, Tech.IsoDep, Tech.Ndef), byteArrayOf(0x44, 3), 0x20)
    else TagIdentity(tag.uid, setOf(Tech.NfcA, Tech.Ndef), byteArrayOf(0x44, 0), 0)
    override val ndef: NdefAccess? = if (look == FakeLook.Named) null else FakeNdef(tag, ::step)
    override val classic: ClassicAccess? = null

    override suspend fun transceive(command: ByteArray): ByteArray {
        step()
        if (asleep) throw TagLostException() // A real chip stays silent until it is selected again.
        val known = when (look) { FakeLook.Named -> true; FakeLook.Unnamed -> command.firstOrNull()?.u() in setOf(0x30, 0xA2); FakeLook.OtherType -> false }
        return tag.answer(command).takeIf { known } ?: run { asleep = true; throw TagRefusedException() }
    }

    private suspend fun step() {
        if (delayMs > 0) delay(delayMs)
        if (++commands > loseAfter) throw TagLostException()
    }

    override suspend fun reconnect() {
        if (commands >= loseAfter) throw TagLostException()
        asleep = false
        tag.reselect()
    }

    override suspend fun isPresent(): Boolean { if (delayMs > 0) delay(delayMs); return ++commands <= loseAfter }
    override fun close() = Unit
}
