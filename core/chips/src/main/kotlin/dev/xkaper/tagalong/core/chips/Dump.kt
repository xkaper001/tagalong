package dev.xkaper.tagalong.core.chips

import dev.xkaper.tagalong.core.ndef.NdefCodec
import dev.xkaper.tagalong.core.ndef.NdefFormatException
import dev.xkaper.tagalong.core.ndef.NdefRecord
import dev.xkaper.tagalong.core.ndef.RecordCodec
import dev.xkaper.tagalong.core.ndef.RecordType
import dev.xkaper.tagalong.core.ndef.Tlv
import dev.xkaper.tagalong.core.ndef.hexToBytesOrNull
import dev.xkaper.tagalong.core.ndef.toHex
import dev.xkaper.tagalong.core.ndef.u
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A copy of a tag's memory. [unitSize] is 4 for Type 2 pages and 16 for MIFARE Classic blocks. */
class TagDump(
    val chip: ChipModel,
    val memory: ByteArray,
    val unitSize: Int = 4,
    /** Pages or blocks that could not be read. Their bytes are zero in [memory]. */
    val unreadable: Set<Int> = emptySet(),
    val uid: ByteArray = ByteArray(0),
) {
    val units get() = memory.size / unitSize
    fun unit(index: Int): ByteArray = memory.copyOfRange(index * unitSize, (index + 1) * unitSize)

    val userMemory: ByteArray?
        get() = chip.layout?.let { l ->
            if (memory.size < (l.lastUserPage + 1) * 4) null else memory.copyOfRange(l.firstUserPage * 4, (l.lastUserPage + 1) * 4)
        }

    fun records(): List<NdefRecord> = try {
        userMemory?.let(Tlv::find)?.let { NdefCodec.parse(it.message) }.orEmpty()
    } catch (_: NdefFormatException) { emptyList() }
}

enum class DumpFormat(val extension: String) { Bin("bin"), Hex("hex"), Json("json"), Mct("mct") }

class DumpFormatException(message: String) : Exception(message)

object Dumps {
    @Serializable
    private data class JsonDump(
        val format: String = "tagalong-dump", val version: Int = 1, val chip: String, val uid: String,
        val unitSize: Int, val units: List<String?>,
    )

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    /** MCT is the text format of the "MIFARE Classic Tool" app, so it only fits MIFARE Classic. */
    fun formatsFor(dump: TagDump) = if (dump.chip.family == ChipFamily.Classic) DumpFormat.entries else DumpFormat.entries - DumpFormat.Mct

    fun export(dump: TagDump, format: DumpFormat): ByteArray = when (format) {
        DumpFormat.Bin -> dump.memory
        DumpFormat.Hex -> (0 until dump.units).joinToString("\n", postfix = "\n") { line(dump, it) }.encodeToByteArray()
        DumpFormat.Json -> json.encodeToString(JsonDump.serializer(), JsonDump(
            chip = dump.chip.name, uid = dump.uid.toHex(), unitSize = dump.unitSize,
            units = (0 until dump.units).map { if (it in dump.unreadable) null else dump.unit(it).toHex() },
        )).encodeToByteArray()
        DumpFormat.Mct -> {
            if (dump.unitSize != 16) throw DumpFormatException("MCT files hold MIFARE Classic cards only")
            buildString {
                var block = 0
                var sector = 0
                while (block < dump.units) {
                    append("+Sector: ").append(sector).append('\n')
                    repeat(ClassicLayout.blocksInSector(sector)) { append(line(dump, block++)).append('\n') }
                    sector++
                }
            }.trimEnd('\n').encodeToByteArray()
        }
    }

    private fun line(dump: TagDump, i: Int) = if (i in dump.unreadable) "-".repeat(dump.unitSize * 2) else dump.unit(i).toHex()

    fun import(bytes: ByteArray): TagDump {
        if (bytes.size > 1_000_000) throw DumpFormatException("This file is too large to be a tag")
        val text = runCatching { bytes.decodeToString(throwOnInvalidSequence = true) }.getOrNull()?.trim()
        if (text != null && text.startsWith("{")) return fromJson(text)
        if (text != null && text.startsWith("+Sector")) return fromLines(text.lines().filterNot { it.startsWith("+") }, 16)
        if (text != null && text.isNotEmpty() && text.all { it.isWhitespace() || it == '-' || it in "0123456789abcdefABCDEF" }) {
            val lines = text.lines().map { l -> l.filterNot(Char::isWhitespace) }.filter { it.isNotEmpty() }
            return if (lines.size == 1) build(lines[0].hexToBytesOrNull() ?: throw DumpFormatException("The hex digits do not pair up"), emptySet())
            else fromLines(lines, lines[0].length / 2)
        }
        return build(bytes, emptySet())
    }

    private fun fromJson(text: String): TagDump {
        val d = try { json.decodeFromString(JsonDump.serializer(), text) } catch (_: Exception) { throw DumpFormatException("This JSON file is not a tag dump") }
        if (d.format != "tagalong-dump" || d.unitSize !in setOf(4, 16) || d.units.size > 1024) throw DumpFormatException("This JSON file is not a tag dump")
        val dump = fromLines(d.units.map { it ?: "-".repeat(d.unitSize * 2) }, d.unitSize)
        val chip = ChipModel.entries.firstOrNull { it.name == d.chip }
        if (chip?.layout != null && chip.layout.totalPages != d.units.size) throw DumpFormatException("The file is not complete")
        return TagDump(chip ?: dump.chip, dump.memory, d.unitSize, dump.unreadable, d.uid.hexToBytesOrNull() ?: dump.uid)
    }

    private fun fromLines(raw: List<String>, unit: Int): TagDump {
        val lines = raw.map(String::trim).filter { it.isNotEmpty() }
        if (unit != 4 && unit != 16) throw DumpFormatException("Each line must hold 4 or 16 bytes")
        val unreadable = HashSet<Int>()
        val memory = ByteArray(lines.size * unit)
        lines.forEachIndexed { i, line ->
            if (line.length != unit * 2) throw DumpFormatException("Line ${i + 1} has the wrong length")
            // MCT marks single unknown keys with dashes too. A line with any dash counts as not read.
            val data = if ('-' in line) { unreadable += i; ByteArray(unit) } else line.hexToBytesOrNull() ?: throw DumpFormatException("Line ${i + 1} is not hex")
            data.copyInto(memory, i * unit)
        }
        return build(memory, unreadable)
    }

    /** Plain bytes hold no version answer. A whole serial number that does not start with 04, NXP's code, belongs to another maker. */
    private fun otherMaker(memory: ByteArray): Boolean {
        val (a, b) = ChipIdentifier.checkBytes(memory.copyOfRange(0, 3) + memory.copyOfRange(4, 8))
        return memory[0].u() != 0x04 && memory[3] == a && memory[8] == b
    }

    private fun build(memory: ByteArray, unreadable: Set<Int>): TagDump {
        val chip = when (memory.size) {
            // 20 and 41 page chips exist as NTAG and as Ultralight EV1, so the size alone cannot name them.
            45 * 4 -> if (otherMaker(memory)) ChipModel.Ntag213Compatible else ChipModel.Ntag213
            135 * 4 -> if (otherMaker(memory)) ChipModel.Ntag215Compatible else ChipModel.Ntag215
            231 * 4 -> if (otherMaker(memory)) ChipModel.Ntag216Compatible else ChipModel.Ntag216
            320 -> ChipModel.ClassicMini
            1024 -> ChipModel.Classic1K
            4096 -> ChipModel.Classic4K
            else -> if (memory.isEmpty() || memory.size % 4 != 0) throw DumpFormatException("The size does not match any known tag") else ChipModel.Unknown
        }
        val classic = chip.family == ChipFamily.Classic
        val uid = if (!classic && memory.size >= 8) memory.copyOfRange(0, 3) + memory.copyOfRange(4, 8) else memory.copyOf(minOf(4, memory.size))
        return TagDump(chip, memory, if (classic) 16 else 4, unreadable, uid)
    }
}

/** MIFARE Classic: sectors 0 to 31 have 4 blocks, sectors 32 to 39 have 16. */
object ClassicLayout {
    fun blocksInSector(sector: Int) = if (sector < 32) 4 else 16
    fun firstBlock(sector: Int) = if (sector < 32) sector * 4 else 128 + (sector - 32) * 16
    fun sectors(chip: ChipModel) = when (chip) { ChipModel.ClassicMini -> 5; ChipModel.Classic4K -> 40; else -> 16 }
    fun isTrailer(block: Int) = if (block < 128) block % 4 == 3 else (block - 128) % 16 == 15
}

enum class Region { Serial, Setup, Records, Free }

object MemoryMap {
    /** What each page is for. Page 2 also holds lock bits, but it is drawn with the serial it finishes. */
    fun regions(dump: TagDump): List<Region> {
        val layout = dump.chip.layout
        if (layout == null || dump.units != layout.totalPages) {
            if (dump.chip.family == ChipFamily.Classic) return List(dump.units) {
                when { it == 0 -> Region.Serial; ClassicLayout.isTrailer(it) -> Region.Setup; dump.unit(it).any { b -> b != 0.toByte() } -> Region.Records; else -> Region.Free }
            }
            return List(dump.units) { if (it < 3) Region.Serial else if (it == 3) Region.Setup else if (dump.unit(it).any { b -> b != 0.toByte() }) Region.Records else Region.Free }
        }
        val used = try { Tlv.find(dump.userMemory!!)?.usedBytes ?: 0 } catch (_: NdefFormatException) { layout.userBytes }
        val lastRecordPage = layout.firstUserPage + (used + 3) / 4 - 1
        return List(dump.units) { page ->
            when {
                page < 3 -> Region.Serial
                page == 3 || page > layout.lastUserPage -> Region.Setup
                page <= lastRecordPage -> Region.Records
                else -> Region.Free
            }
        }
    }

    fun ascii(bytes: ByteArray): String = bytes.map { val c = it.u(); if (c in 0x20..0x7E) c.toChar() else '·' }.joinToString("")
    fun bits(bytes: ByteArray): String = bytes.joinToString(" ") { it.u().toString(2).padStart(8, '0') }

    /** Pages whose bytes match a hex or text search. */
    fun search(dump: TagDump, query: String): List<Int> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val needles = listOfNotNull(q.hexToBytesOrNull()?.takeIf { it.isNotEmpty() }, q.encodeToByteArray())
        return needles.flatMap { needle ->
            (0..dump.memory.size - needle.size).filter { s -> needle.indices.all { dump.memory[s + it] == needle[it] } }.map { it / dump.unitSize }
        }.distinct().sorted()
    }
}

/** One line of a comparison. */
sealed interface Difference {
    val type: RecordType?
    data class Same(override val type: RecordType?, val value: String) : Difference
    data class Changed(override val type: RecordType?, val left: String?, val right: String?) : Difference
}

object Comparison {
    /** Pairs records of the same type in order. A record on one side only has null on the other. */
    fun records(left: List<NdefRecord>, right: List<NdefRecord>): List<Difference> {
        val rest = right.toMutableList()
        val same = ArrayList<Difference>()
        val open = ArrayList<NdefRecord>()
        for (l in left) if (rest.remove(l)) same += Difference.Same(typeOf(l), text(l)) else open += l
        val changed = open.map { l ->
            val match = rest.firstOrNull { typeOf(it) == typeOf(l) }?.also(rest::remove)
            Difference.Changed(typeOf(l), text(l), match?.let(::text))
        }
        return same + changed + rest.map { Difference.Changed(typeOf(it), null, text(it)) }
    }

    /** User pages that hold different bytes. */
    fun pages(left: TagDump, right: TagDump): List<Int> {
        val layout = left.chip.layout ?: return (0 until minOf(left.units, right.units)).filter { !left.unit(it).contentEquals(right.unit(it)) }
        return (layout.firstUserPage..layout.lastUserPage).filter { it < right.units && it < left.units && !left.unit(it).contentEquals(right.unit(it)) }
    }

    private fun typeOf(r: NdefRecord) = RecordCodec.decode(r)?.type
    private fun text(r: NdefRecord) = RecordCodec.decode(r)?.let(RecordCodec::summary) ?: r.typeName
}

/** Which pages may be copied to another tag: user memory only, never serial, lock or setup pages. */
object RestorePlan {
    fun writes(dump: TagDump, target: ChipModel): List<PageWrite>? {
        val layout = target.layout ?: return null
        if (!dump.chip.sharesMapWith(target) || dump.units != layout.totalPages) return null
        return (layout.firstUserPage..layout.lastUserPage).filterNot { it in dump.unreadable }.map { PageWrite(it, dump.unit(it)) }
    }
}
