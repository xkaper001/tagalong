package dev.xkaper.tagalong.core.data

import dev.xkaper.tagalong.core.ndef.ColumnMapping
import dev.xkaper.tagalong.core.ndef.CsvMapper
import dev.xkaper.tagalong.core.ndef.NdefCodec
import dev.xkaper.tagalong.core.ndef.NdefFormatException
import dev.xkaper.tagalong.core.ndef.NdefRecord
import dev.xkaper.tagalong.core.ndef.RecordCodec
import dev.xkaper.tagalong.core.ndef.hexToBytesOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A row of tags to write: one content many times, or one row of a CSV file each. Saved after every tag, so it can go on later. */
@Serializable
data class Batch(
    val name: String = "", val header: List<String> = emptyList(), val rows: List<List<String>> = emptyList(), val mappings: List<ColumnMapping> = emptyList(),
    /** Set when every tag gets the same content. */
    val sameNdef: String? = null, val copies: Int = 0,
    val done: Set<Int> = emptySet(), val skipped: Set<Int> = emptySet(), val lock: Boolean = false,
) {
    val total: Int get() = if (sameNdef != null) copies else rows.size
    val next: Int? get() = (0 until total).firstOrNull { it !in done && it !in skipped }
    val left: Int get() = total - done.size - skipped.size

    /** Null when this row cannot be written as it is. */
    fun records(index: Int): List<NdefRecord>? {
        if (sameNdef != null) return try { NdefCodec.parse(sameNdef.hexToBytesOrNull() ?: return null) } catch (_: NdefFormatException) { null }
        val drafts = CsvMapper.drafts(rows.getOrNull(index) ?: return null, mappings)
        return drafts.takeIf { d -> d.isNotEmpty() && d.all { RecordCodec.problems(it).isEmpty() } }?.map(RecordCodec::encode)
    }

    fun toJson(): String = json.encodeToString(serializer(), this)

    companion object {
        const val MAX_ROWS = 5000
        private val json = Json { ignoreUnknownKeys = true }
        fun fromJson(text: String): Batch? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()
    }
}
