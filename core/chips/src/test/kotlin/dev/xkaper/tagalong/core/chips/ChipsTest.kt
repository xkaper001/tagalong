package dev.xkaper.tagalong.core.chips

import dev.xkaper.tagalong.core.ndef.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

private fun hex(s: String) = s.hexToBytesOrNull()!!

class SignatureTest {
    // Read from genuine chips, published in Proxmark3 tools/recover_pk.py.
    @Test fun `genuine NTAG21x signatures verify`() {
        assertEquals(OriginalityCheck.Result.Genuine, OriginalityCheck.verify(ChipModel.Ntag215, hex("04E10CDA993C80"),
            hex("8B76052EE42F5567BEB53238B3E3F9950707C0DCC956B5C5EFCFDB709B2D82B3")))
        assertEquals(OriginalityCheck.Result.Genuine, OriginalityCheck.verify(ChipModel.Ntag213, hex("04DB0BDA993C80"),
            hex("6048EFD9417CD10F6B7F1818D471A7FE5B46868D2EABDC6307A1E0AAE139D8D0")))
    }

    @Test fun `genuine Ultralight EV1 signatures verify`() {
        for ((uid, sig) in listOf("04C1285A373080" to "CEA2EB0B3C95D0844A95B824A7553703B3702378033BF0987899DB70151A19E7",
            "04C2285A373080" to "A561506723D422D29ED9F93E60D20B9ED1E05CC1BF81DA19FE500CA0B81CC0ED"))
            assertEquals(OriginalityCheck.Result.Genuine, OriginalityCheck.verify(ChipModel.UltralightEv1Small, hex(uid), hex(sig)))
    }

    @Test fun `a changed serial or signature fails`() {
        val sig = hex("8B76052EE42F5567BEB53238B3E3F9950707C0DCC956B5C5EFCFDB709B2D82B3")
        assertEquals(OriginalityCheck.Result.NoMatch, OriginalityCheck.verify(ChipModel.Ntag215, hex("04E10CDA993C81"), sig))
        assertEquals(OriginalityCheck.Result.NoMatch, OriginalityCheck.verify(ChipModel.Ntag215, hex("04E10CDA993C80"), sig.also { it[5]++ }))
        assertEquals(OriginalityCheck.Result.NoMatch, OriginalityCheck.verify(ChipModel.Ntag215, hex("04E10CDA993C80"), ByteArray(32)))
        assertEquals(OriginalityCheck.Result.NotSupported, OriginalityCheck.verify(ChipModel.Desfire, hex("04E10CDA993C80"), sig))
    }
}

class CommandTest {
    @Test fun `command bytes match the data sheet`() {
        assertEquals("60", NtagCommands.getVersion().toHex())
        assertEquals("3004", NtagCommands.read(4).toHex())
        assertEquals("3A0486", NtagCommands.fastRead(4, 0x86).toHex())
        assertEquals("A20401020304", NtagCommands.write(4, hex("01020304")).toHex())
        assertEquals("3902", NtagCommands.readCounter().toHex())
        assertEquals("3C00", NtagCommands.readSignature().toHex())
        assertEquals("1BFFFFFFFF", NtagCommands.passwordAuth(hex("FFFFFFFF")).toHex())
        assertEquals(212, NtagCommands.parseCounter(hex("D40000")))
    }

    @Test fun `fast read is split to fit the phone`() {
        for (max in listOf(18, 64, 253, 261, 4096)) {
            val ranges = NtagCommands.fastReadRanges(0, 230, max)
            assertEquals((0..230).toList(), ranges.flatMap { it.toList() })
            assertTrue(ranges.all { it.count() * 4 + 2 <= max })
        }
    }

    @Test fun `chips are named only by their answers`() {
        val a = TagIdentity(hex("04A23B1A5C6F80"), setOf(Tech.NfcA), hex("4400"), 0)
        assertEquals(ChipModel.Ntag213, ChipIdentifier.identify(a, hex("0004040201000F03")))
        assertEquals(ChipModel.Ntag215, ChipIdentifier.identify(a, hex("0004040201001103")))
        assertEquals(ChipModel.Ntag216, ChipIdentifier.identify(a, hex("0004040201001303")))
        assertEquals(ChipModel.UltralightEv1Small, ChipIdentifier.identify(a, hex("0004030101000B03")))
        assertEquals(ChipModel.UltralightEv1Large, ChipIdentifier.identify(a, hex("0004030101000E03")))
        assertEquals(ChipModel.Unknown, ChipIdentifier.identify(a, null))
        assertEquals(ChipModel.ClassicOrPlus, ChipIdentifier.identify(TagIdentity(hex("01020304"), setOf(Tech.NfcA), hex("0400"), 0x08), null))
        assertEquals(ChipModel.Desfire, ChipIdentifier.identify(TagIdentity(hex("04A23B1A5C6F80"), setOf(Tech.NfcA, Tech.IsoDep), hex("4403"), 0x20), hex("04010101001805")))
        assertEquals(ChipModel.Icode, ChipIdentifier.identify(TagIdentity(hex("1122334455 0104E0"), setOf(Tech.NfcV)), null))
    }

    @Test fun `chips from other makers are named compatible and never NXP`() {
        val a = TagIdentity(hex("536C93CD530001"), setOf(Tech.NfcA, Tech.Ndef), hex("4400"), 0)
        // The first answer was read on a phone. The other two are assumed from the same format.
        for ((answer, chip) in listOf("0053040201000F03" to ChipModel.Ntag213Compatible, "0053040201001103" to ChipModel.Ntag215Compatible, "0053040201001303" to ChipModel.Ntag216Compatible)) {
            assertEquals(chip, ChipIdentifier.identify(a, hex(answer)))
            assertEquals(chip.original.label + " compatible", chip.label); assertNull(chip.maker)
            assertEquals(chip.original.layout, chip.layout); assertTrue(chip.hasTapCounter && chip.canSetPassword); assertFalse(chip.hasSignature)
            assertEquals(OriginalityCheck.Result.NotSupported, OriginalityCheck.verify(chip, hex("536C93CD530001"), ByteArray(32)))
            assertTrue(chip.sharesMapWith(chip.original) && chip.original.sharesMapWith(chip))
        }
        assertFalse(ChipModel.Ntag213Compatible.sharesMapWith(ChipModel.Ntag215))
        // Every other checked byte still has to match, and other sizes and families stay unknown.
        for (bad in listOf("0153040201000F03", "0053030201000F03", "0053040202000F03", "0053040201001203", "0053040201000F04", "0053040101000B03", "0053030101000B03", "0053040201000F"))
            assertEquals(bad, ChipModel.Unknown, ChipIdentifier.identify(a, hex(bad)))
    }

    @Test fun `user memory sizes match the data sheet`() {
        assertEquals(listOf(144, 504, 888), listOf(ChipModel.Ntag213, ChipModel.Ntag215, ChipModel.Ntag216).map { it.layout!!.userBytes })
        assertEquals(listOf(180, 540, 924), listOf(ChipModel.Ntag213, ChipModel.Ntag215, ChipModel.Ntag216).map { it.layout!!.totalBytes })
        assertEquals(48, ChipModel.UltralightEv1Small.layout!!.userBytes)
        assertEquals(128, ChipModel.UltralightEv1Large.layout!!.userBytes)
        for (chip in ChipModel.entries) chip.layout?.let { assertEquals(it.totalPages - 1, it.packPage) }
    }

    @Test fun `password text`() {
        assertEquals("66726F67", TagPassword.parse("frog")!!.toHex())
        assertEquals("DEADBEEF", TagPassword.parse("deadBEEF")!!.toHex())
        assertNull(TagPassword.parse("abc")); assertNull(TagPassword.parse("notahex!")); assertNull(TagPassword.parse("né12"))
    }
}

class PlanTest {
    private val layout = ChipModel.Ntag215.layout!!
    // Strong modulation on, counter on, and marker values in reserved bytes to prove they survive.
    private val config = ChipConfig(hex("040500FF"), hex("10050607"))

    @Test fun `password goes first and the start page last`() {
        val plan = ProtectionPlans.setPassword(layout, config, hex("66726F67"), hex("1234"), 4, hideContent = true, stopAfterTries = 7)
        assertEquals(listOf(133, 134, 132, 131), plan.map { it.page })
        assertEquals(listOf("66726F67", "12340000", "97050607", "04050004"), plan.map { it.data.toHex() })
    }

    @Test fun `removing opens the tag first`() {
        val on = ChipConfig(hex("04050004"), hex("97050607"))
        val plan = ProtectionPlans.removePassword(layout, on)
        assertEquals(listOf("040500FF", "10050607", "FFFFFFFF", "00000000"), plan.map { it.data.toHex() })
        assertEquals(131, plan.first().page)
    }

    @Test fun `locked setup is refused`() {
        val locked = ChipConfig(hex("040000FF"), hex("40000000"))
        assertThrows(IllegalStateException::class.java) { ProtectionPlans.setPassword(layout, locked, ByteArray(4), ByteArray(2), 4, false) }
    }

    @Test fun `lock plan covers every page and leaves reserved bits alone`() {
        assertEquals(listOf(3 to "0000000F", 40 to "FF0F3F00", 2 to "0000FFFF"), ProtectionPlans.lockForGood(ChipModel.Ntag213.layout!!).map { it.page to it.data.toHex() })
        assertEquals("FF000F00", ProtectionPlans.lockForGood(layout)[1].data.toHex())
        assertEquals("FF3F7F00", ProtectionPlans.lockForGood(ChipModel.Ntag216.layout!!)[1].data.toHex())
        assertEquals(LockState.Open, ProtectionPlans.lockState(layout, hex("A9480000"), hex("000000BD")))
        assertEquals(LockState.PartlyLocked, ProtectionPlans.lockState(layout, hex("A948F0FF"), hex("000000BD")))
        assertEquals(LockState.Locked, ProtectionPlans.lockState(layout, hex("A948FFFF"), hex("FF000FBD")))
    }

    @Test fun `mirror position matches the data sheet example`() {
        // Tables 19 and 20: factory lock block, then the link. The mirror starts in page 0C, byte 1.
        val prefix = hex("0103A00C34")
        val record = UriRecord.encode("http://www.nxp.com/index.html?m=" + MirrorPlan.placeholder(Mirror.Both))
        val image = Tlv.wrap(NdefCodec.encode(listOf(record)), prefix)
        val offset = MirrorPlan.offsetInImage(image, Mirror.Both)!!
        val writes = MirrorPlan.config(ChipModel.Ntag213.layout!!, ChipConfig(hex("040000FF"), hex("00050000")), Mirror.Both, offset)
        assertEquals("D4000CFF", writes.last().data.toHex())
        assertEquals("10050000", writes.first().data.toHex())
        assertEquals("04E141124C2880x003F31", MirrorPlan.preview(Mirror.Both, hex("04E141124C2880"), 0x3F31))
    }

    @Test fun `mirror that would leave user memory is refused`() {
        assertThrows(IllegalArgumentException::class.java) { MirrorPlan.config(layout, config, Mirror.Both, layout.userBytes - 20) }
    }

    @Test fun `mirror finds the block at the end of a link ending in zeros`() {
        val image = Tlv.wrap(NdefCodec.encode(listOf(UriRecord.encode("https://a.example/100" + MirrorPlan.placeholder(Mirror.Serial)))))
        assertEquals(image.size - 1 - 14, MirrorPlan.offsetInImage(image, Mirror.Serial))
    }
}

class DumpTest {
    private val file = File("../../fixtures/studio-guest-ntag215.hex").readBytes()
    private val dump = Dumps.import(file)

    @Test fun `fixture imports as NTAG215`() {
        assertEquals(ChipModel.Ntag215, dump.chip)
        assertEquals("04A23B1A5C6F80", dump.uid.toHex())
        assertEquals(3, dump.records().size)
        val (bcc0, bcc1) = ChipIdentifier.checkBytes(dump.uid)
        assertEquals(dump.memory[3], bcc0); assertEquals(dump.memory[8], bcc1)
        val regions = MemoryMap.regions(dump)
        assertEquals(mapOf(Region.Serial to 3, Region.Setup to 6, Region.Records to 40, Region.Free to 86), regions.groupingBy { it }.eachCount())
    }

    @Test fun `every format round trips`() {
        for (f in Dumps.formatsFor(dump)) {
            val back = Dumps.import(Dumps.export(dump, f))
            assertArrayEquals(f.name, dump.memory, back.memory); assertEquals(dump.chip, back.chip)
        }
        assertFalse(DumpFormat.Mct in Dumps.formatsFor(dump))
        val classic = TagDump(ChipModel.Classic1K, ByteArray(1024) { it.toByte() }, 16, setOf(7))
        for (f in DumpFormat.entries - DumpFormat.Bin) {
            val back = Dumps.import(Dumps.export(classic, f))
            assertEquals(setOf(7), back.unreadable); assertEquals(16, back.unitSize)
            assertArrayEquals(classic.unit(8), back.unit(8))
        }
        assertTrue(Dumps.export(classic, DumpFormat.Mct).decodeToString().startsWith("+Sector: 0\n000102"))
    }

    @Test fun `broken files are refused`() {
        for (bad in listOf("", "{}", "{\"format\":\"x\"}", "0102\n010203", "ABC", "+Sector: 0\nZZ"))
            assertThrows(bad, DumpFormatException::class.java) { Dumps.import(bad.encodeToByteArray()) }
        val random = java.util.Random(3)
        repeat(5000) { try { Dumps.import(ByteArray(random.nextInt(700)).also(random::nextBytes)) } catch (_: DumpFormatException) {} }
    }

    @Test fun `restore touches data pages only`() {
        val writes = RestorePlan.writes(dump, ChipModel.Ntag215)!!
        assertEquals((4..129).toList(), writes.map { it.page })
        assertNull(RestorePlan.writes(dump, ChipModel.Ntag213))
    }

    @Test fun `dumps of compatible chips keep their name and fit their twin`() {
        val pages = ByteArray(180).also { hex("536C9324CD5300019F480000E1101200").copyInto(it) }
        val twin = Dumps.import(pages)
        assertEquals(ChipModel.Ntag213Compatible, twin.chip)
        for (f in Dumps.formatsFor(twin)) assertEquals(f.name, ChipModel.Ntag213Compatible, Dumps.import(Dumps.export(twin, f)).chip)
        assertEquals("a serial number that does not add up says nothing", ChipModel.Ntag213, Dumps.import(pages.copyOf().also { it[3] = 0 }).chip)
        assertEquals((4..39).toList(), RestorePlan.writes(twin, ChipModel.Ntag213)!!.map { it.page })
        assertNotNull(RestorePlan.writes(TagDump(ChipModel.Ntag213, pages), ChipModel.Ntag213Compatible))
        assertNull(RestorePlan.writes(twin, ChipModel.Ntag215Compatible)); assertNull(RestorePlan.writes(TagDump(ChipModel.Unknown, pages), ChipModel.Ntag213))
        assertEquals(listOf(9), Comparison.pages(twin, TagDump(ChipModel.Ntag213, pages.copyOf().also { it[36] = 1 })))
    }

    @Test fun `comparison pairs records by type`() {
        val left = dump.records()
        val right = listOf(left[2], left[0], RecordCodec.encode(Draft.of(RecordType.Wifi, FieldId.Network to "Fern Lobby", FieldId.Password to "x", FieldId.Security to "WPA2")))
        val result = Comparison.records(left, right)
        assertEquals(2, result.count { it is Difference.Same })
        assertEquals(Difference.Changed(RecordType.Wifi, "Fern Studio Guest", "Fern Lobby"), result.last())
        assertEquals(listOf(Difference.Changed(RecordType.Text, null, "Ask at the desk for help")), Comparison.records(left.take(2), left).filterIsInstance<Difference.Changed>())
    }

    @Test fun `search finds text and hex`() {
        assertEquals(listOf(6), MemoryMap.search(dump, "erns")); assertEquals(listOf(0), MemoryMap.search(dump, "A2 3B"))
    }
}
