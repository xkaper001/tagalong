package dev.xkaper.tagalong.core.ndef

/** Why a tag's content could not be understood. Tag content is untrusted, so this is an expected result. */
class NdefFormatException(message: String) : Exception(message)

object Tnf {
    const val EMPTY = 0
    const val WELL_KNOWN = 1
    const val MIME = 2
    const val ABSOLUTE_URI = 3
    const val EXTERNAL = 4
    const val UNKNOWN = 5
    const val UNCHANGED = 6
}

/** One NDEF record (NFC Forum NDEF 1.0). */
class NdefRecord(
    val tnf: Int,
    val type: ByteArray,
    val payload: ByteArray,
    val id: ByteArray = ByteArray(0),
) {
    init {
        require(tnf in 0..5) { "tnf $tnf" }
        require(type.size <= 255 && id.size <= 255)
    }

    val typeName: String get() = type.decodeToString()

    /** Size on the tag, header included. */
    val encodedSize: Int
        get() = 1 + 1 + (if (payload.size < 256) 1 else 4) + (if (id.isNotEmpty()) 1 else 0) +
            type.size + id.size + payload.size

    override fun equals(other: Any?) = other is NdefRecord && tnf == other.tnf &&
        type.contentEquals(other.type) && payload.contentEquals(other.payload) && id.contentEquals(other.id)

    override fun hashCode() = ((tnf * 31 + type.contentHashCode()) * 31 + payload.contentHashCode()) * 31 + id.contentHashCode()

    override fun toString() = "NdefRecord(tnf=$tnf, type=$typeName, ${payload.size} bytes)"
}

object NdefCodec {
    private const val MB = 0x80
    private const val ME = 0x40
    private const val CF = 0x20
    private const val SR = 0x10
    private const val IL = 0x08

    fun encode(records: List<NdefRecord>): ByteArray {
        val list = records.ifEmpty { listOf(NdefRecord(Tnf.EMPTY, ByteArray(0), ByteArray(0))) }
        val out = ByteArray(list.sumOf { it.encodedSize })
        var p = 0
        list.forEachIndexed { index, r ->
            val short = r.payload.size < 256
            var flags = r.tnf
            if (index == 0) flags = flags or MB
            if (index == list.lastIndex) flags = flags or ME
            if (short) flags = flags or SR
            if (r.id.isNotEmpty()) flags = flags or IL
            out[p++] = flags.toByte()
            out[p++] = r.type.size.toByte()
            if (short) {
                out[p++] = r.payload.size.toByte()
            } else {
                for (shift in intArrayOf(24, 16, 8, 0)) out[p++] = (r.payload.size ushr shift).toByte()
            }
            if (r.id.isNotEmpty()) out[p++] = r.id.size.toByte()
            r.type.copyInto(out, p); p += r.type.size
            r.id.copyInto(out, p); p += r.id.size
            r.payload.copyInto(out, p); p += r.payload.size
        }
        return out
    }

    /** Parses a whole message. Throws [NdefFormatException] on anything malformed or cut short. */
    fun parse(bytes: ByteArray): List<NdefRecord> {
        if (bytes.isEmpty()) return emptyList()
        val out = ArrayList<NdefRecord>()
        var p = 0
        var ended = false
        var chunkTnf = -1
        var chunkType = ByteArray(0)
        var chunkId = ByteArray(0)
        var chunks = ByteArray(0)

        fun need(n: Int) {
            if (n < 0 || p > bytes.size - n) throw NdefFormatException("The record is cut short")
        }

        while (!ended) {
            need(2)
            val flags = bytes[p++].u()
            val first = p == 1
            if ((flags and MB != 0) != first) throw NdefFormatException("The start marker is in the wrong place")
            val typeLength = bytes[p++].u()
            val length: Int
            if (flags and SR != 0) {
                need(1); length = bytes[p++].u()
            } else {
                need(4)
                var l = 0L
                repeat(4) { l = (l shl 8) or bytes[p++].u().toLong() }
                if (l > bytes.size) throw NdefFormatException("The record is cut short")
                length = l.toInt()
            }
            val idLength = if (flags and IL != 0) { need(1); bytes[p++].u() } else 0
            need(typeLength + idLength + length)
            val type = bytes.copyOfRange(p, p + typeLength); p += typeLength
            val id = bytes.copyOfRange(p, p + idLength); p += idLength
            val payload = bytes.copyOfRange(p, p + length); p += length
            val tnf = flags and 0x07
            val more = flags and CF != 0
            ended = flags and ME != 0
            if (more && ended) throw NdefFormatException("The last record is unfinished")

            if (chunkTnf >= 0) {
                if (tnf != Tnf.UNCHANGED || typeLength != 0 || idLength != 0) throw NdefFormatException("A split record is broken")
                chunks += payload
                if (!more) {
                    out += NdefRecord(chunkTnf, chunkType, chunks, chunkId)
                    chunkTnf = -1
                }
            } else {
                if (tnf > Tnf.UNKNOWN) throw NdefFormatException("Unknown record form")
                if (tnf == Tnf.EMPTY && (typeLength or idLength or length) != 0) throw NdefFormatException("An empty record has content")
                if (tnf == Tnf.UNKNOWN && typeLength != 0) throw NdefFormatException("Unknown record form")
                if (more) {
                    chunkTnf = tnf; chunkType = type; chunkId = id; chunks = payload
                } else {
                    out += NdefRecord(tnf, type, payload, id)
                }
            }
        }
        return out.filterNot { it.tnf == Tnf.EMPTY }
    }
}

/**
 * The Type 2 Tag wrapper (NFC Forum T2T): a 03 block that holds the message, closed by FE.
 * Bytes before it (lock control and similar blocks written by the factory) are kept.
 */
object Tlv {
    private const val NULL = 0x00
    private const val LOCK_CONTROL = 0x01
    private const val MEMORY_CONTROL = 0x02
    private const val NDEF = 0x03
    private const val TERMINATOR = 0xFE

    class Found(val prefix: ByteArray, val message: ByteArray, val usedBytes: Int, val messageOffset: Int)

    fun wrap(message: ByteArray, prefix: ByteArray = ByteArray(0)): ByteArray {
        val header = if (message.size < 0xFF) byteArrayOf(NDEF.toByte(), message.size.toByte())
        else byteArrayOf(NDEF.toByte(), 0xFF.toByte(), (message.size ushr 8).toByte(), message.size.toByte())
        return prefix + header + message + TERMINATOR.toByte()
    }

    fun overhead(messageSize: Int): Int = if (messageSize < 0xFF) 3 else 5

    /** Finds the message in user memory. Null means there is no NDEF block at all. */
    fun find(memory: ByteArray): Found? {
        var p = 0
        while (p < memory.size) {
            when (val tag = memory[p].u()) {
                NULL -> p++
                TERMINATOR -> return null
                else -> {
                    if (p + 1 >= memory.size) return null
                    var length = memory[p + 1].u()
                    var start = p + 2
                    if (length == 0xFF) {
                        if (p + 3 >= memory.size) throw NdefFormatException("The content size is cut short")
                        length = (memory[p + 2].u() shl 8) or memory[p + 3].u()
                        start = p + 4
                    }
                    if (start + length > memory.size) {
                        if (tag == NDEF) throw NdefFormatException("The content is cut short")
                        return null
                    }
                    if (tag == NDEF) {
                        val end = start + length
                        val terminated = end < memory.size && memory[end].u() == TERMINATOR
                        return Found(memory.copyOf(p), memory.copyOfRange(start, end), end + if (terminated) 1 else 0, start)
                    }
                    p = start + length
                }
            }
        }
        return null
    }

    /**
     * True when a lock or memory control block in [prefix] keeps bytes for the chip between [from] and [until], counted from page 0.
     * A message may then jump over them, and this parser does not. Layout from the NFC Forum Type 2 Tag specification:
     * the first byte holds a page (high half) and a byte in it (low half), the second a size,
     * and the low half of the third the bytes per page as a power of two.
     */
    fun hasReserved(prefix: ByteArray, from: Int, until: Int): Boolean {
        var p = 0
        while (p < prefix.size) {
            val tag = prefix[p].u()
            if (tag == NULL) { p++; continue }
            val length = prefix.getOrNull(p + 1)?.u() ?: return false
            if ((tag == LOCK_CONTROL || tag == MEMORY_CONTROL) && length == 3 && p + 4 < prefix.size) {
                val position = prefix[p + 2].u()
                val size = prefix[p + 3].u().let { if (it == 0) 256 else it }.let { if (tag == LOCK_CONTROL) (it + 7) / 8 else it }
                val start = (position shr 4) * (1 shl (prefix[p + 4].u() and 0x0F)) + (position and 0x0F)
                if (start < until && start + size > from) return true
            }
            p += 2 + length
        }
        return false
    }

    /** Only lock and memory control blocks are worth keeping in front of a new message. */
    fun keepablePrefix(memory: ByteArray): ByteArray {
        val prefix = try { find(memory)?.prefix } catch (_: NdefFormatException) { null } ?: return ByteArray(0)
        var p = 0
        while (p < prefix.size) {
            when (prefix[p].u()) {
                NULL -> p++
                LOCK_CONTROL, MEMORY_CONTROL -> p += 2 + (prefix.getOrNull(p + 1)?.u() ?: return ByteArray(0))
                else -> return ByteArray(0)
            }
        }
        return prefix
    }
}

/** Uses the real encoded size to say what fits. User memory sizes are from the NXP NTAG213/215/216 data sheet, section 8.5. */
object TagSize {
    val ntags = listOf("NTAG213" to 144, "NTAG215" to 504, "NTAG216" to 888)

    fun usedBytes(records: List<NdefRecord>): Int {
        if (records.isEmpty()) return 0
        val message = records.sumOf { it.encodedSize }
        return message + Tlv.overhead(message)
    }

    fun smallestNtag(bytes: Int): Pair<String, Int>? = ntags.firstOrNull { bytes <= it.second }
}
