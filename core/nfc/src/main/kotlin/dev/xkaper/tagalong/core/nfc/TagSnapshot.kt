package dev.xkaper.tagalong.core.nfc

import dev.xkaper.tagalong.core.chips.ChipFamily
import dev.xkaper.tagalong.core.chips.ChipModel
import dev.xkaper.tagalong.core.chips.LockState
import dev.xkaper.tagalong.core.chips.TagDump
import dev.xkaper.tagalong.core.ndef.NdefCodec
import dev.xkaper.tagalong.core.ndef.NdefFormatException
import dev.xkaper.tagalong.core.ndef.NdefRecord
import dev.xkaper.tagalong.core.ndef.hexToBytesOrNull
import dev.xkaper.tagalong.core.ndef.toHex
import kotlinx.serialization.Serializable

enum class Access { Open, ReadOnly, PartlyLocked, PasswordToWrite, PasswordToRead, Unknown }

/** What one read found. */
data class TagSnapshot(
    val uid: ByteArray,
    val chip: ChipModel,
    val records: List<NdefRecord>,
    val usedBytes: Int,
    /** Null when the tag did not say how much it holds. */
    val capacity: Int?,
    val access: Access,
    val dump: TagDump? = null,
    /** Null when the chip has no counter or it is switched off. */
    val taps: Int? = null,
    val signature: ByteArray? = null,
    /** The content is there but broken. */
    val unreadableContent: Boolean = false,
    val blank: Boolean = records.isEmpty(),
    val readAt: Long = 0,
) {
    val uidText: String get() = uid.toHex(":")
    val free: Int? get() = capacity?.let { (it - usedBytes).coerceAtLeast(0) }
    val standard: Standard get() = when (chip.family) {
        ChipFamily.Type2 -> Standard.Type2A
        ChipFamily.Classic -> Standard.ClassicA
        ChipFamily.Desfire, ChipFamily.Type4 -> Standard.Type4
        ChipFamily.Icode -> Standard.Type5V
        ChipFamily.Felica -> Standard.Type3F
        ChipFamily.TypeB -> Standard.TypeB
        ChipFamily.Unknown -> Standard.Unknown
    }

    override fun equals(other: Any?) = other is TagSnapshot && uid.contentEquals(other.uid) && readAt == other.readAt &&
        records == other.records && access == other.access && taps == other.taps && dump === other.dump
    override fun hashCode() = uid.contentHashCode() * 31 + readAt.hashCode()

    fun store() = StoredSnapshot(
        uid.toHex(), chip.name, if (records.isEmpty()) "" else NdefCodec.encode(records).toHex(), usedBytes, capacity, access.name,
        dump?.memory?.toHex(), dump?.unitSize ?: 4, dump?.unreadable.orEmpty().toList(), taps, signature?.toHex(), readAt,
    )
}

enum class Standard { Type2A, ClassicA, Type4, Type5V, Type3F, TypeB, Unknown }

/** The saved form. It can hold a Wi-Fi password, so it is only ever stored encrypted. */
@Serializable
data class StoredSnapshot(
    val uid: String, val chip: String, val ndef: String, val used: Int, val capacity: Int?, val access: String,
    val memory: String? = null, val unitSize: Int = 4, val unreadable: List<Int> = emptyList(),
    val taps: Int? = null, val signature: String? = null, val readAt: Long = 0,
) {
    fun restore(): TagSnapshot {
        val model = ChipModel.entries.firstOrNull { it.name == chip } ?: ChipModel.Unknown
        val id = uid.hexToBytesOrNull() ?: ByteArray(0)
        return TagSnapshot(
            uid = id, chip = model,
            records = try { NdefCodec.parse(ndef.hexToBytesOrNull() ?: ByteArray(0)) } catch (_: NdefFormatException) { emptyList() },
            usedBytes = used, capacity = capacity, access = Access.entries.firstOrNull { it.name == access } ?: Access.Unknown,
            dump = memory?.hexToBytesOrNull()?.let { TagDump(model, it, unitSize, unreadable.toSet(), id) },
            taps = taps, signature = signature?.hexToBytesOrNull(), readAt = readAt,
        )
    }
}

/** Adapts the lock bits and password setup into one plain answer. */
internal fun accessOf(lock: LockState, passwordActive: Boolean, readsNeedPassword: Boolean): Access = when {
    lock == LockState.Locked -> Access.ReadOnly
    passwordActive && readsNeedPassword -> Access.PasswordToRead
    passwordActive -> Access.PasswordToWrite
    lock == LockState.PartlyLocked -> Access.PartlyLocked
    else -> Access.Open
}
