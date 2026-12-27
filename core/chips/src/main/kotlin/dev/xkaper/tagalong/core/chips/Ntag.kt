package dev.xkaper.tagalong.core.chips

import dev.xkaper.tagalong.core.ndef.hexToBytesOrNull
import dev.xkaper.tagalong.core.ndef.u

/** Command bytes from the NXP NTAG213/215/216 data sheet, table 22. The reader adds the checksum. */
object NtagCommands {
    fun getVersion() = byteArrayOf(0x60)
    fun read(page: Int) = byteArrayOf(0x30, page(page))
    fun fastRead(start: Int, end: Int): ByteArray {
        require(end >= start)
        return byteArrayOf(0x3A, page(start), page(end))
    }
    fun write(page: Int, data: ByteArray): ByteArray {
        require(data.size == 4)
        return byteArrayOf(0xA2.toByte(), page(page)) + data
    }
    fun readCounter() = byteArrayOf(0x39, 0x02)
    fun readSignature() = byteArrayOf(0x3C, 0x00)
    fun passwordAuth(password: ByteArray): ByteArray {
        require(password.size == 4)
        return byteArrayOf(0x1B) + password
    }

    private fun page(p: Int): Byte { require(p in 0..0xFF); return p.toByte() }

    /** The counter arrives low byte first: D4 00 00 is 212. */
    fun parseCounter(answer: ByteArray): Int? =
        if (answer.size == 3) answer[0].u() or (answer[1].u() shl 8) or (answer[2].u() shl 16) else null

    /** Page ranges whose answers fit [maxTransceive] bytes, leaving room for the two checksum bytes. */
    fun fastReadRanges(start: Int, end: Int, maxTransceive: Int): List<IntRange> {
        val pages = ((maxTransceive - 2) / 4).coerceIn(1, 60)
        return (start..end step pages).map { it..minOf(it + pages - 1, end) }
    }

    /** What a typed command does, for the console. Null when it is not one this app knows. */
    fun describe(command: ByteArray): CommandInfo? {
        if (command.isEmpty()) return null
        return when (command[0].u()) {
            0x60 -> CommandInfo(CommandKind.GetVersion)
            0x30 -> command.getOrNull(1)?.let { CommandInfo(CommandKind.Read, it.u()) }
            0x3A -> if (command.size == 3) CommandInfo(CommandKind.FastRead, command[1].u(), command[2].u()) else null
            0xA2 -> command.getOrNull(1)?.let { CommandInfo(CommandKind.Write, it.u()) }
            0x39 -> CommandInfo(CommandKind.ReadCounter)
            0x3C -> CommandInfo(CommandKind.ReadSignature)
            0x1B -> CommandInfo(CommandKind.PasswordAuth)
            else -> null
        }
    }

    /** Raw commands that can change a tag for good, so the console warns first. */
    fun isRisky(command: ByteArray, layout: Type2Layout?): Boolean {
        val first = command.firstOrNull()?.u() ?: return false
        if (first != 0xA2 && first != 0xA0) return false
        val page = command.getOrNull(1)?.u() ?: return true
        return layout == null || page < layout.firstUserPage || page > layout.lastUserPage
    }
}

enum class CommandKind { GetVersion, Read, FastRead, Write, ReadCounter, ReadSignature, PasswordAuth }
data class CommandInfo(val kind: CommandKind, val page: Int = -1, val endPage: Int = -1)

/** One page write. A plan is a list of these in the only safe order. */
class PageWrite(val page: Int, val data: ByteArray) {
    override fun equals(other: Any?) = other is PageWrite && page == other.page && data.contentEquals(other.data)
    override fun hashCode() = page * 31 + data.contentHashCode()
    override fun toString() = "PageWrite($page, ${data.joinToString { it.u().toString(16) }})"
}

/** Reads the two setup pages. Bit positions: NTAG21x data sheet, tables 8 to 11. */
class ChipConfig(val cfg0: ByteArray, val cfg1: ByteArray) {
    init { require(cfg0.size == 4 && cfg1.size == 4) }

    private val access get() = cfg1[0].u()
    val firstProtectedPage get() = cfg0[3].u()
    val readsNeedPassword get() = access and PROT != 0
    val configLocked get() = access and CFGLCK != 0
    val counterEnabled get() = access and NFC_CNT_EN != 0
    val triesLimit get() = access and AUTHLIM
    val mirrorMode get() = cfg0[0].u() ushr 6
    val mirrorPage get() = cfg0[2].u()
    val mirrorByte get() = (cfg0[0].u() ushr 4) and 0x03

    fun passwordActive(layout: Type2Layout) = firstProtectedPage < layout.totalPages

    companion object {
        const val PROT = 0x80
        const val CFGLCK = 0x40
        const val NFC_CNT_EN = 0x10
        const val AUTHLIM = 0x07
    }
}

object TagPassword {
    /** "4 characters or 8 hex digits". Null when it is neither. */
    fun parse(text: String): ByteArray? = when (text.length) {
        4 -> if (text.all { it.code in 0x20..0x7E }) text.encodeToByteArray() else null
        8 -> text.takeIf { t -> t.none { it.isWhitespace() || it == ':' || it == '-' } }?.hexToBytesOrNull()
        else -> null
    }
}

object ProtectionPlans {
    /**
     * Order matters. The password and its answer go first and the start page last. If the tag moves away in
     * between, it is either still open or protected by a password the user knows. Other setup bits are kept.
     */
    fun setPassword(
        layout: Type2Layout, current: ChipConfig, password: ByteArray, pack: ByteArray,
        fromPage: Int, hideContent: Boolean, stopAfterTries: Int = 0,
    ): List<PageWrite> {
        require(password.size == 4 && pack.size == 2)
        require(fromPage in 0 until layout.totalPages && stopAfterTries in 0..7)
        check(!current.configLocked) { "The setup of this chip is locked" }
        val access = (current.cfg1[0].u() and (ChipConfig.PROT or ChipConfig.AUTHLIM).inv()) or
            (if (hideContent) ChipConfig.PROT else 0) or stopAfterTries
        return listOf(
            PageWrite(layout.passwordPage, password.copyOf()),
            PageWrite(layout.packPage, byteArrayOf(pack[0], pack[1], 0, 0)),
            PageWrite(layout.cfg1, current.cfg1.copyOf().also { it[0] = access.toByte() }),
            PageWrite(layout.cfg0, current.cfg0.copyOf().also { it[3] = fromPage.toByte() }),
        )
    }

    /** Needs a successful password check first. Opens the start page first, then cleans up to factory values. */
    fun removePassword(layout: Type2Layout, current: ChipConfig): List<PageWrite> {
        check(!current.configLocked) { "The setup of this chip is locked" }
        val access = current.cfg1[0].u() and (ChipConfig.PROT or ChipConfig.AUTHLIM).inv()
        return listOf(
            PageWrite(layout.cfg0, current.cfg0.copyOf().also { it[3] = 0xFF.toByte() }),
            PageWrite(layout.cfg1, current.cfg1.copyOf().also { it[0] = access.toByte() }),
            PageWrite(layout.passwordPage, ByteArray(4) { 0xFF.toByte() }),
            PageWrite(layout.packPage, ByteArray(4)),
        )
    }

    /**
     * Permanent. Marks the content read-only in the capability container, locks pages 10h and up,
     * then the first sixteen pages and the lock bits themselves.
     */
    fun lockForGood(layout: Type2Layout): List<PageWrite> = buildList {
        add(PageWrite(3, byteArrayOf(0, 0, 0, 0x0F))) // Page 3 is OR-ed by the chip, so only these bits are added.
        layout.dynamicLockPage?.let { page ->
            add(PageWrite(page, ByteArray(4) { i -> layout.dynamicLockAll.getOrElse(i) { 0 }.toByte() }))
        }
        add(PageWrite(2, byteArrayOf(0, 0, 0xFF.toByte(), 0xFF.toByte()))) // Bytes 0 and 1 are ignored by the chip.
    }

    /** True when any user page is locked. [page2] and [dynamic] are the raw lock pages. */
    fun lockState(layout: Type2Layout, page2: ByteArray, dynamic: ByteArray?): LockState {
        val low = page2[2].u(); val high = page2[3].u()
        var locked = 0
        for (page in 4..minOf(15, layout.lastUserPage)) {
            val bit = if (page < 8) low and (1 shl page) else high and (1 shl (page - 8))
            if (bit != 0) locked++
        }
        val firstPages = minOf(15, layout.lastUserPage) - 3
        var dynamicAll = true
        var dynamicAny = false
        if (layout.dynamicLockPage != null) {
            // The first two lock bytes hold the page locks. The third only freezes them.
            for (i in 0..1) {
                val want = layout.dynamicLockAll[i]
                val have = (dynamic?.getOrNull(i)?.u() ?: 0) and want
                if (have != 0) dynamicAny = true
                if (have != want) dynamicAll = false
            }
        }
        return when {
            locked == firstPages && dynamicAll -> LockState.Locked
            locked > 0 || dynamicAny -> LockState.PartlyLocked
            else -> LockState.Open
        }
    }
}

enum class LockState { Open, PartlyLocked, Locked }

enum class Mirror(val code: Int, val length: Int) { None(0, 0), Serial(1, 14), Counter(2, 6), Both(3, 21) }

/** Serial and counter mirroring, NTAG21x data sheet section 8.7. */
object MirrorPlan {
    fun placeholder(mirror: Mirror) = when (mirror) {
        Mirror.None -> ""
        Mirror.Serial -> "0".repeat(14)
        Mirror.Counter -> "0".repeat(6)
        Mirror.Both -> "0".repeat(14) + "x" + "0".repeat(6)
    }

    /** What the chip will show in place of the zeros. */
    fun preview(mirror: Mirror, uid: ByteArray, taps: Int): String {
        val serial = uid.joinToString("") { it.u().toString(16).uppercase().padStart(2, '0') }
        val count = taps.toString(16).uppercase().padStart(6, '0')
        return when (mirror) { Mirror.None -> ""; Mirror.Serial -> serial; Mirror.Counter -> count; Mirror.Both -> serial + "x" + count }
    }

    /**
     * [offset] is where the zeros start, counted from the first user byte (page 4).
     * It must be computed from the real encoded record, see [offsetInImage].
     */
    fun config(layout: Type2Layout, current: ChipConfig, mirror: Mirror, offset: Int): List<PageWrite> {
        check(!current.configLocked) { "The setup of this chip is locked" }
        require(offset >= 0 && offset + mirror.length <= layout.userBytes) { "The mirror would leave user memory" }
        val page = layout.firstUserPage + offset / 4
        val byte = offset % 4
        val mode = (current.cfg0[0].u() and 0x0F) or (mirror.code shl 6) or (byte shl 4)
        val access = if (mirror == Mirror.Counter || mirror == Mirror.Both) current.cfg1[0].u() or ChipConfig.NFC_CNT_EN else current.cfg1[0].u()
        return listOf(
            PageWrite(layout.cfg1, current.cfg1.copyOf().also { it[0] = access.toByte() }),
            PageWrite(layout.cfg0, current.cfg0.copyOf().also {
                it[0] = mode.toByte()
                it[2] = (if (mirror == Mirror.None) 0 else page).toByte()
            }),
        )
    }

    /** Finds the zeros in the bytes that will be written. They must be there exactly once. */
    fun offsetInImage(image: ByteArray, mirror: Mirror): Int? {
        val needle = placeholder(mirror).encodeToByteArray()
        if (needle.isEmpty()) return null
        val hits = (0..image.size - needle.size).filter { start -> needle.indices.all { image[start + it] == needle[it] } }
        // A link that already ends in a zero gives overlapping hits. The last one is the block we added at the end.
        return hits.lastOrNull()
    }
}
