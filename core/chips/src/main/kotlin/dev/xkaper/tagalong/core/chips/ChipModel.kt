package dev.xkaper.tagalong.core.chips

import dev.xkaper.tagalong.core.ndef.u

enum class ChipFamily { Type2, Classic, Desfire, Type4, Icode, Felica, TypeB, Unknown }

/**
 * Page map of a Type 2 chip.
 *
 * Sources: NXP "NTAG213/215/216" rev. 3.2 sections 8.5 to 8.5.7, "NTAG210/212" section 8.5
 * and "MF0ULX1" rev. 3.3 section 8.5.
 */
data class Type2Layout(
    val totalPages: Int,
    val lastUserPage: Int,
    /** Page with the dynamic lock bytes, or null when the chip has none. */
    val dynamicLockPage: Int?,
    /** Value that locks every page and freezes the locks. Bits marked RFUI stay 0. */
    val dynamicLockAll: List<Int>,
    val cfg0: Int,
) {
    val firstUserPage get() = 4
    val cfg1 get() = cfg0 + 1
    val passwordPage get() = cfg0 + 2
    val packPage get() = cfg0 + 3
    val userBytes get() = (lastUserPage - firstUserPage + 1) * 4
    val totalBytes get() = totalPages * 4
}

private val map213 = Type2Layout(45, 39, 40, listOf(0xFF, 0x0F, 0x3F), 41)
private val map215 = Type2Layout(135, 129, 130, listOf(0xFF, 0x00, 0x0F), 131)
private val map216 = Type2Layout(231, 225, 226, listOf(0xFF, 0x3F, 0x7F), 227)

enum class ChipModel(
    val label: String,
    val maker: String?,
    val family: ChipFamily,
    val layout: Type2Layout? = null,
    /** NTAG21x only: tap counter at address 02 and mirroring of serial and counter. */
    val hasTapCounter: Boolean = false,
    val hasSignature: Boolean = false,
) {
    Ntag210("NTAG210", "NXP", ChipFamily.Type2, Type2Layout(20, 15, null, emptyList(), 16), hasSignature = true),
    Ntag212("NTAG212", "NXP", ChipFamily.Type2, Type2Layout(41, 35, 36, listOf(0xFF, 0x03, 0x1F), 37), hasSignature = true),
    Ntag213("NTAG213", "NXP", ChipFamily.Type2, map213, true, true),
    Ntag215("NTAG215", "NXP", ChipFamily.Type2, map215, true, true),
    Ntag216("NTAG216", "NXP", ChipFamily.Type2, map216, true, true),
    /**
     * Chips from other makers that answer like an NTAG21x, apart from the maker byte. The 213 kind was read on a phone:
     * version answer 00 53 04 02 01 00 0F 03. 215 and 216 are assumed from the same answer format.
     * The maker stays unnamed, and there is no NXP signature to check.
     */
    Ntag213Compatible("NTAG213 compatible", null, ChipFamily.Type2, map213, hasTapCounter = true),
    Ntag215Compatible("NTAG215 compatible", null, ChipFamily.Type2, map215, hasTapCounter = true),
    Ntag216Compatible("NTAG216 compatible", null, ChipFamily.Type2, map216, hasTapCounter = true),
    UltralightEv1Small("MIFARE Ultralight EV1 (48 bytes)", "NXP", ChipFamily.Type2, Type2Layout(20, 15, null, emptyList(), 16), hasSignature = true),
    UltralightEv1Large("MIFARE Ultralight EV1 (128 bytes)", "NXP", ChipFamily.Type2, Type2Layout(41, 35, 36, listOf(0xFF, 0x03, 0x1F), 37), hasSignature = true),
    UltralightC("MIFARE Ultralight C", "NXP", ChipFamily.Type2),
    Ultralight("MIFARE Ultralight", "NXP", ChipFamily.Type2),
    ClassicMini("MIFARE Classic Mini", "NXP", ChipFamily.Classic),
    Classic1K("MIFARE Classic 1K", "NXP", ChipFamily.Classic),
    Classic4K("MIFARE Classic 4K", "NXP", ChipFamily.Classic),
    ClassicOrPlus("MIFARE Classic or Plus", null, ChipFamily.Classic),
    Plus("MIFARE Plus", "NXP", ChipFamily.Type4),
    Desfire("MIFARE DESFire", "NXP", ChipFamily.Desfire),
    NtagType4("NTAG, Type 4", "NXP", ChipFamily.Type4),
    Icode("ICODE", "NXP", ChipFamily.Icode),
    Iso15693("ISO 15693 tag", null, ChipFamily.Icode),
    Felica("FeliCa", "Sony", ChipFamily.Felica),
    TypeB("Type B card", null, ChipFamily.TypeB),
    Type4("ISO 14443-4 card", null, ChipFamily.Type4),
    Unknown("Unknown", null, ChipFamily.Unknown);

    val canSetPassword get() = layout != null

    /** The NXP chip whose page map this one shares. Every other chip only matches itself. */
    val original: ChipModel get() = when (this) { Ntag213Compatible -> Ntag213; Ntag215Compatible -> Ntag215; Ntag216Compatible -> Ntag216; else -> this }

    /** True when memory pages of one chip mean the same on the other, so they can be compared and copied. */
    fun sharesMapWith(other: ChipModel) = original == other.original
}

enum class Tech { NfcA, NfcB, NfcF, NfcV, IsoDep, Ndef, NdefFormatable, MifareClassic, MifareUltralight }

/** Everything the reader learned before sending a command. */
class TagIdentity(
    val uid: ByteArray,
    val techs: Set<Tech>,
    /** As sent by the tag, low byte first: NTAG answers 44 00. */
    val atqa: ByteArray = ByteArray(0),
    val sak: Int? = null,
    val classicSize: Int? = null,
    val ultralightType: UltralightKind = UltralightKind.NotReported,
)

enum class UltralightKind { NotReported, Plain, C }

object ChipIdentifier {
    /**
     * Names a chip only when its answers say so. [version] is the GET_VERSION answer:
     * 8 bytes from Type 2 chips, or the first 7 byte frame from DESFire style chips.
     */
    fun identify(id: TagIdentity, version: ByteArray?): ChipModel {
        if (version != null) fromVersion(id, version)?.let { return it }
        return when {
            Tech.MifareClassic in id.techs || id.sak?.let { it and 0x08 != 0 } == true -> when (id.classicSize) {
                320 -> ChipModel.ClassicMini
                1024 -> ChipModel.Classic1K
                4096 -> ChipModel.Classic4K
                // SAK 08 and 18 are shared with MIFARE Plus (NXP AN10833, table 4), so do not guess.
                else -> ChipModel.ClassicOrPlus
            }
            id.ultralightType == UltralightKind.C -> ChipModel.UltralightC
            id.ultralightType == UltralightKind.Plain && id.sak == 0 && id.uid.firstOrNull()?.u() == 0x04 -> ChipModel.Ultralight
            Tech.NfcV in id.techs -> if (isNxpIcode(id.uid)) ChipModel.Icode else ChipModel.Iso15693
            Tech.NfcF in id.techs -> ChipModel.Felica
            Tech.NfcB in id.techs -> ChipModel.TypeB
            Tech.IsoDep in id.techs -> ChipModel.Type4
            else -> ChipModel.Unknown
        }
    }

    private fun fromVersion(id: TagIdentity, v: ByteArray): ChipModel? {
        if (v.size == 8) {
            if (v[0].u() != 0 || v[4].u() != 0x01 || v[7].u() != 0x03) return null
            val size = v[6].u()
            // Byte 1 is the maker. 04 is NXP.
            if (v[1].u() != 0x04) return when (v[2].u() to size) {
                0x04 to 0x0F -> ChipModel.Ntag213Compatible
                0x04 to 0x11 -> ChipModel.Ntag215Compatible
                0x04 to 0x13 -> ChipModel.Ntag216Compatible
                else -> null
            }
            return when (v[2].u() to size) {
                0x04 to 0x0B -> ChipModel.Ntag210
                0x04 to 0x0E -> ChipModel.Ntag212
                0x04 to 0x0F -> ChipModel.Ntag213
                0x04 to 0x11 -> ChipModel.Ntag215
                0x04 to 0x13 -> ChipModel.Ntag216
                0x03 to 0x0B -> ChipModel.UltralightEv1Small
                0x03 to 0x0E -> ChipModel.UltralightEv1Large
                else -> null
            }
        }
        if (v.size == 7 && v[0].u() == 0x04 && Tech.IsoDep in id.techs) {
            // Low nibble of the product type, NXP AN10833 table 1.
            return when (v[1].u() and 0x0F) {
                0x01 -> ChipModel.Desfire
                0x02 -> ChipModel.Plus
                0x04 -> ChipModel.NtagType4
                else -> null
            }
        }
        return null
    }

    /** ISO 15693 serials start with E0 and the maker code. 04 is NXP. */
    private fun isNxpIcode(uid: ByteArray): Boolean {
        val msbFirst = if (uid.lastOrNull()?.u() == 0xE0) uid.reversedArray() else uid
        return msbFirst.size == 8 && msbFirst[0].u() == 0xE0 && msbFirst[1].u() == 0x04
    }

    /** The two check bytes of a 7 byte serial number, ISO/IEC 14443-3. */
    fun checkBytes(uid: ByteArray): Pair<Byte, Byte> {
        require(uid.size == 7)
        val a = 0x88 xor uid[0].u() xor uid[1].u() xor uid[2].u()
        val b = uid[3].u() xor uid[4].u() xor uid[5].u() xor uid[6].u()
        return a.toByte() to b.toByte()
    }
}
