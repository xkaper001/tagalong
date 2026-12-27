package dev.xkaper.tagalong.core.nfc

import dev.xkaper.tagalong.core.chips.*
import dev.xkaper.tagalong.core.ndef.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.File

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TagOperationsTest {
    private val uid = "04A23B1A5C6F80".hexToBytesOrNull()!!
    private val fixture = File("../../fixtures/studio-guest-ntag215.hex").readLines().filter(String::isNotBlank).map { it.hexToBytesOrNull()!! }.reduce(ByteArray::plus)
    private val frog = TagPassword.parse("frog")!!
    private val pack = byteArrayOf(0x12, 0x34)
    private val text = listOf(TextRecord.encode("Hello"))

    private fun ops(tag: FakeTag, loseAfter: Int = Int.MAX_VALUE, max: Int = 253) = TagOperations(FakeTagSession(tag, loseAfter, maxTransceive = max), now = { 1L })
    private fun studio() = FakeTag(ChipModel.Ntag215, uid, fixture)

    private suspend fun problem(block: suspend () -> Unit): Problem? = try { block(); null } catch (e: TagProblemException) { e.problem }

    @Test fun `reads the fixture`() = runTest {
        for (max in listOf(18, 64, 253)) {
            val s = ops(studio(), max = max).read()
            assertEquals(ChipModel.Ntag215, s.chip)
            assertEquals(listOf(29, 94, 31), s.records.map { it.encodedSize })
            assertEquals(157, s.usedBytes); assertEquals(504, s.capacity); assertEquals(347, s.free)
            assertEquals(Access.Open, s.access); assertNull("counter is off", s.taps)
            assertEquals(s.records, s.store().restore().records)
        }
    }

    /** The blank tag from the first phone test, page by page as it answered. */
    private fun measured() = FakeTag(ChipModel.Ntag213Compatible, "536C93CD530001".hexToBytesOrNull()!!).also { t ->
        "536C9324CD5300019F480000E11012000103A00C340300FE".hexToBytesOrNull()!!.copyInto(t.memory)
        "000000BD040000FF00050000".hexToBytesOrNull()!!.copyInto(t.memory, 0x28 * 4)
    }

    @Test fun `the simulated compatible tag answers like the real one`() {
        fun ask(command: String) = measured().answer(command.hexToBytesOrNull()!!)?.toHex()
        assertEquals("0053040201000F03", ask("60"))
        assertEquals("536C9324CD5300019F480000E1101200", ask("3000"))
        assertEquals("040000FF000500000000000000000000", ask("3029"))
        assertEquals("00".repeat(32), ask("3C00")); assertNull(ask("3902"))
        assertEquals(360, ask("3A002C")!!.length)
    }

    @Test fun `a compatible tag can be read, written, dumped, protected and counted`() = runTest {
        val tag = measured()
        val blank = ops(tag).read()
        assertEquals(ChipModel.Ntag213Compatible, blank.chip); assertEquals(144, blank.capacity); assertEquals(Access.Open, blank.access)
        assertTrue(blank.blank); assertEquals(180, blank.dump!!.memory.size); assertNull("not an NXP signature", blank.signature); assertNull(blank.taps)
        ops(tag).write(text)
        assertEquals(text, ops(tag).read().records)
        assertEquals("the factory block stays", "0103A00C34", tag.memory.copyOfRange(16, 21).toHex())
        ops(tag).setPassword(frog, pack, 4, hideContent = false, stopAfterTries = 0, oldPassword = null)
        assertEquals(Problem.PasswordNeeded, problem { ops(tag).erase() })
        ops(tag).removePassword(frog)
        ops(tag).enableCounter()
        assertNotNull(ops(tag).read().taps)
        // Saved and opened again, also by the page map of its NXP twin.
        val saved = ops(tag).read().store().restore()
        assertEquals(ChipModel.Ntag213Compatible, saved.chip)
        val twin = FakeTag(ChipModel.Ntag213, uid)
        ops(twin).restore(saved.dump!!)
        assertEquals(text, ops(twin).read().records)
        ops(tag).wipe(); ops(tag).restore(ops(twin).read().dump!!)
        assertEquals(text, ops(tag).read().records)
        assertEquals(ChipModel.Unknown, saved.store().copy(chip = "Unknown", memory = null).restore().chip)
    }

    @Test fun `every record type survives a write and read back on every NTAG that fits`() = runTest {
        val drafts = RecordType.entries.map { t ->
            t.fields.fold(Draft.blank(t)) { d, f -> d.with(f.id, d[f.id].ifEmpty { value(t, f) }) }
        }
        for (d in drafts) for (chip in listOf(ChipModel.Ntag213, ChipModel.Ntag215, ChipModel.Ntag216)) {
            assertEquals("${d.type}", emptySet<FieldId>(), RecordCodec.problems(d))
            val records = listOf(RecordCodec.encode(d))
            val tag = FakeTag(chip, uid)
            if (TagSize.usedBytes(records) > chip.layout!!.userBytes) { assertEquals(Problem.TooLarge, problem { ops(tag).write(records) }); continue }
            ops(tag).write(records)
            assertEquals("${d.type}", records, ops(tag).read().records)
        }
    }

    private fun value(t: RecordType, f: FieldSpec) = when (f.kind) {
        FieldKind.Url -> "https://fern.example/a"; FieldKind.Email -> "a@fern.example"; FieldKind.Phone -> "+15550100"
        FieldKind.Number -> "12.5"; FieldKind.DateTime -> "2026-03-14T09:30"; FieldKind.App -> "com.example.app"; FieldKind.Hex -> ""
        FieldKind.Password -> "password1"
        else -> if (f.id == FieldId.MacAddress) "AA:BB:CC:DD:EE:FF" else if (f.id == FieldId.MimeType) "text/plain" else "Value"
    }

    @Test fun `an interruption at any point leaves no half message`() = runTest {
        val newRecords = listOf(TextRecord.encode("x".repeat(300)))
        var finished = false
        var cut = 0
        while (!finished) {
            val tag = studio()
            val o = ops(tag, loseAfter = cut)
            try { o.write(newRecords); finished = true } catch (_: TagLostException) {
                val after = ops(tag).read()
                assertFalse(after.unreadableContent)
                assertTrue("cut $cut", after.records.size == 3 || after.records.isEmpty() || after.records == newRecords)
                if (after.records.isEmpty()) assertTrue(o.changedSomething)
                if (!o.changedSomething) assertEquals(3, after.records.size)
                // The same job can finish the write.
                ops(tag).write(newRecords)
                assertEquals(newRecords, ops(tag).read().records)
            }
            cut++
        }
        assertTrue(cut > 80)
    }

    @Test fun `reading never reports a change`() = runTest {
        for (cut in 0..4) { val o = ops(studio(), loseAfter = cut); try { o.read() } catch (_: TagLostException) {}; assertFalse(o.changedSomething) }
    }

    @Test fun `password can be set, used and removed, at any interruption`() = runTest {
        var cut = 0
        var finished = false
        while (!finished) {
            val tag = studio()
            try { ops(tag, loseAfter = cut).setPassword(frog, pack, 4, hideContent = true, stopAfterTries = 0, oldPassword = null); finished = true } catch (_: TagLostException) {}
            // Never protected by anything but the password the user typed.
            val open = problem { ops(tag).write(text) } == null
            if (!open) ops(tag).write(text, WriteOptions(password = frog))
            assertEquals(text, ops(tag).read(frog).records)
            cut++
        }
        val tag = studio()
        ops(tag).setPassword(frog, pack, 4, true, 0, null)
        val hidden = ops(tag).read()
        assertEquals(Access.PasswordToRead, hidden.access); assertTrue(hidden.records.isEmpty())
        assertEquals(Problem.PasswordNeeded, problem { ops(tag).write(text) })
        assertEquals(Problem.WrongPassword, problem { ops(tag).removePassword(TagPassword.parse("toad")!!) })
        assertEquals(3, ops(tag).read(frog).records.size)
        ops(tag).removePassword(frog)
        assertEquals(Access.Open, ops(tag).read().access)
        // The strong modulation bit was there before and still is.
        assertEquals(0x04, tag.memory[131 * 4].toInt())
    }

    @Test fun `write only password leaves content readable`() = runTest {
        val tag = studio()
        ops(tag).setPassword(frog, pack, 4, hideContent = false, stopAfterTries = 0, oldPassword = null)
        val s = ops(tag).read()
        assertEquals(Access.PasswordToWrite, s.access); assertEquals(3, s.records.size)
        ops(tag).setPassword(TagPassword.parse("toad")!!, pack, 4, false, 0, oldPassword = frog)
        ops(tag).erase(TagPassword.parse("toad")!!)
        assertTrue(ops(tag).read().blank)
    }

    @Test fun `seven wrong tries block the chip`() = runTest {
        val tag = studio()
        ops(tag).setPassword(frog, pack, 4, true, 7, null)
        repeat(7) { assertEquals(Problem.WrongPassword, problem { ops(tag).removePassword(TagPassword.parse("toad")!!) }) }
        assertEquals(Problem.WrongPassword, problem { ops(tag).removePassword(frog) })
    }

    @Test fun `lock is complete on every chip`() = runTest {
        for (chip in ChipModel.entries.filter { it.layout != null }) {
            val tag = FakeTag(chip, uid)
            ops(tag).write(text)
            ops(tag).lockForGood()
            val s = ops(tag).read()
            assertEquals(chip.name, Access.ReadOnly, s.access); assertEquals(text, s.records)
            assertEquals(Problem.Locked, problem { ops(tag).erase() })
            val layout = chip.layout!!
            for (page in 3..layout.lastUserPage) assertNull("${chip.name} page $page", tag.answer(NtagCommands.write(page, ByteArray(4))))
        }
    }

    @Test fun `erase and wipe`() = runTest {
        val tag = studio()
        ops(tag).erase()
        assertTrue(ops(tag).read().blank)
        assertNotEquals(0, tag.memory[40].toInt()) // Erase removes the message, not every byte.
        ops(tag).wipe()
        assertTrue(tag.memory.copyOfRange(20, 520).all { it == 0.toByte() })
        assertTrue(ops(tag).read().blank)
    }

    @Test fun `an empty chip without a container gets formatted`() = runTest {
        val tag = FakeTag(ChipModel.UltralightEv1Small, uid)
        tag.memory.fill(0, 12, 20)
        ops(tag).write(text)
        assertEquals("E1100600", tag.memory.copyOfRange(12, 16).toHex())
        assertEquals(text, ops(tag).read().records)
    }

    @Test fun `restore copies data pages and nothing else`() = runTest {
        val dump = ops(studio()).read().dump!!
        val other = FakeTag(ChipModel.Ntag215, "04E10CDA993C80".hexToBytesOrNull()!!)
        ops(other).restore(dump)
        val s = ops(other).read()
        assertEquals(3, s.records.size); assertEquals("04:E1:0C:DA:99:3C:80", s.uidText)
        assertEquals(Problem.DifferentChip, problem { ops(FakeTag(ChipModel.Ntag213, uid)).restore(dump) })
    }

    @Test fun `mirrored link and counter`() = runTest {
        val tag = studio()
        ops(tag).writeMirroredLink("https://fernstudio.example/tap?m=", Mirror.Both)
        tag.counter = 211
        val s = ops(tag).read()
        assertEquals("https://fernstudio.example/tap?m=04A23B1A5C6F80x0000D4", UriRecord.decode(s.records.single()))
        assertEquals(212, s.taps)
        // A plain write afterwards must not be overwritten by the old mirror.
        val long = listOf(TextRecord.encode("y".repeat(120)))
        ops(tag).write(long)
        assertEquals(long, ops(tag).read().records)
        val plain = studio(); ops(plain).enableCounter(); assertNotNull(ops(plain).read().taps)
    }

    @Test fun `byte editor refuses setup pages without a warning`() = runTest {
        val tag = studio()
        val edit = listOf(PageWrite(131, byteArrayOf(4, 0, 0, 0)))
        assertEquals(Problem.Refused, problem { ops(tag).editPages(edit, uid, null, false) })
        assertEquals(Problem.DifferentChip, problem { ops(tag).editPages(edit, ByteArray(7), null, true) })
        ops(tag).editPages(listOf(PageWrite(60, byteArrayOf(1, 2, 3, 4))), uid, null, false)
        assertEquals("01020304", tag.memory.copyOfRange(240, 244).toHex())
    }

    private fun android(tag: FakeTag, look: FakeLook = FakeLook.Unnamed) = TagOperations(FakeTagSession(tag, look = look), now = { 1L })
    private fun words(n: Int) = listOf(TextRecord.encode("w".repeat(n)))

    @Test fun `the fake reads through Android like the phone did`() = runTest {
        val tag = FakeTag(ChipModel.Ntag213, uid)
        val blank = FakeTagSession(tag, look = FakeLook.Unnamed).ndef!!
        blank.write(NdefCodec.encode(text)); assertNull("nothing after a blank tag", blank.read())
        val full = FakeTagSession(tag, look = FakeLook.Unnamed).ndef!!
        assertEquals("the next touch is right", text, NdefCodec.parse(full.read()!!))
        full.write(NdefCodec.encode(words(60))); assertTrue("cut", runCatching { full.read() }.exceptionOrNull() is NdefFormatException)
    }

    @Test fun `a write that changes the size is checked on a tag without a page map`() = runTest {
        for (chip in listOf(ChipModel.Ntag213, ChipModel.Ntag215)) {
            val tag = FakeTag(chip, uid)
            for (records in listOf(words(5), words(100), words(20), words(20), text, emptyList(), text)) {
                val o = android(tag)
                assertEquals(ChipModel.Unknown, o.identify())
                assertTrue(o.write(records).checked)
                assertEquals("the same touch reads the new content", records, o.read().records)
                assertEquals(records, android(tag).read().records)
            }
        }
        val long = FakeTag(ChipModel.Ntag215, uid)
        assertTrue(android(long).write(words(300)).checked); assertEquals(words(300), android(long).read().records)
    }

    @Test fun `other tag types are written but only checked when that is certain`() = runTest {
        val tag = FakeTag(ChipModel.Ntag213, uid)
        for (records in listOf(words(5), words(100))) {
            val o = android(tag, FakeLook.OtherType)
            assertFalse(o.write(records).checked)
            assertEquals("never the old content", records, o.read().records)
            assertEquals(records, android(tag, FakeLook.OtherType).read().records)
        }
        assertTrue("same size", android(tag, FakeLook.OtherType).write(listOf(TextRecord.encode("v".repeat(100)))).checked)
        android(tag, FakeLook.OtherType).erase()
        assertTrue(android(tag, FakeLook.OtherType).read().blank)
    }

    @Test fun `a tag is only locked once its content is checked`() = runTest {
        val tag = FakeTag(ChipModel.Ntag213, uid).apply { lockedByAndroid = false }
        val lock = WriteOptions(lockAfter = true)
        assertEquals(Problem.NotLocked, problem { android(tag, FakeLook.OtherType).write(words(50), lock) })
        assertEquals(false, tag.lockedByAndroid)
        // The next touch finds a message of the same size, so now it can be checked.
        assertTrue(android(tag, FakeLook.OtherType).write(words(50), lock).checked)
        assertEquals(true, tag.lockedByAndroid)
        // Switching the check off is the user's own choice.
        val other = FakeTag(ChipModel.Ntag213, uid).apply { lockedByAndroid = false }
        android(other, FakeLook.OtherType).write(words(50), WriteOptions(check = false, lockAfter = true))
        assertEquals(true, other.lockedByAndroid)
    }

    @Test fun `a real mismatch still fails`() = runTest {
        for (look in FakeLook.entries) {
            val tag = FakeTag(ChipModel.Ntag213, uid)
            android(tag, look).write(words(50))
            tag.corruptsWrites = true
            assertEquals(look.name, Problem.CheckFailed, problem { android(tag, look).write(listOf(TextRecord.encode("v".repeat(50)))) })
            if (look != FakeLook.OtherType) assertEquals(look.name, Problem.CheckFailed, problem { android(tag, look).write(words(90)) })
        }
    }

    @Test fun `reserved bytes inside a message leave it unchecked`() = runTest {
        val tag = FakeTag(ChipModel.Ntag213, uid)
        "02033204040300FE".hexToBytesOrNull()!!.copyInto(tag.memory, 16) // 4 bytes from byte 50 on.
        assertFalse(android(tag).write(words(60)).checked)
        assertTrue(android(tag).write(words(10)).checked)
    }

    @Test fun `workbench tells a lost read from a lost write`() = runTest {
        val bench = TagWorkbench(CoroutineScope(StandardTestDispatcher(testScheduler)), now = { 1 })
        val read = TagJob(JobKind.Read) { o, _ -> o.read() }
        bench.idleJob = { read }
        bench.onTag(FakeTagSession(studio(), loseAfter = 2)); advanceUntilIdle()
        assertFalse((bench.state.value as BenchState.Interrupted).mayHaveChanged)
        bench.start(TagJob(JobKind.Write, writes = true) { o, _ -> o.write(text) })
        val tag = studio()
        bench.onTag(FakeTagSession(tag, loseAfter = 10)); advanceUntilIdle()
        assertTrue((bench.state.value as BenchState.Interrupted).mayHaveChanged)
        bench.retry(); bench.onTag(FakeTagSession(tag)); advanceUntilIdle()
        assertTrue(bench.state.value is BenchState.Done)
        bench.cancel(); assertEquals(BenchState.Idle, bench.state.value)
    }

    /** A workbench with a clock the test moves by hand. */
    private inner class Bench(scope: kotlinx.coroutines.test.TestScope) {
        var time = 0L
        var reads = 0
        val bench = TagWorkbench(CoroutineScope(StandardTestDispatcher(scope.testScheduler)), now = { 1 }, restMillis = NfcModule.REST_MILLIS, clock = { time })
        val settle = { scope.advanceUntilIdle() }
        val state get() = bench.state.value
        init { bench.idleJob = { TagJob(JobKind.Read) { o, _ -> reads++; o.read() } } }
        fun report(tag: FakeTag, at: Long) { time = at; bench.onTag(FakeTagSession(tag)); settle() }
        fun write(records: List<NdefRecord>) = TagJob(JobKind.Write, writes = true) { o, _ -> writes++; o.write(records) }.also(bench::start)
        var writes = 0
    }

    @Test fun `a new touch after a failed check writes again`() = runTest {
        val b = Bench(this); val tag = studio().also { it.corruptsWrites = true }
        val job = b.write(text)
        b.report(tag, 0)
        assertEquals(Problem.CheckFailed, (b.state as BenchState.Failed).problem)
        tag.corruptsWrites = false
        b.report(tag, 5_000)
        assertSame(job, (b.state as BenchState.Done).job); assertEquals(2, b.writes); assertEquals(0, b.reads)
        assertEquals(text, ops(tag).read().records)
    }

    @Test fun `a tag that stays on the phone is not written again and again`() = runTest {
        val b = Bench(this); val tag = studio().also { it.corruptsWrites = true }
        b.write(text); b.report(tag, 0)
        val failed = b.state
        for (i in 1L..20) b.report(tag, i * 1_400)
        assertSame("the message stays", failed, b.state); assertEquals(1, b.writes); assertEquals(0, b.reads)
        // Lifted for longer than the rest, then touched again.
        b.report(tag, 20 * 1_400 + NfcModule.REST_MILLIS)
        assertEquals(2, b.writes)
        // Try again does not wait.
        b.bench.retry(); b.report(tag, b.time + 100); assertEquals(3, b.writes)
    }

    @Test fun `only the failed tag is written again`() = runTest {
        val b = Bench(this); val tag = studio().also { it.corruptsWrites = true }
        b.write(text); b.report(tag, 0)
        val other = FakeTag(ChipModel.Ntag215, "04E10CDA993C80".hexToBytesOrNull()!!)
        b.report(other, 100)
        assertEquals(1, b.writes); assertEquals(1, b.reads); assertTrue(ops(other).read().blank)
    }

    @Test fun `failures that promise nothing are not written again`() = runTest {
        val b = Bench(this); val small = FakeTag(ChipModel.Ntag213, uid)
        b.write(words(400)); b.report(small, 0)
        assertEquals(Problem.TooLarge, (b.state as BenchState.Failed).problem)
        b.report(small, 5_000)
        assertEquals(1, b.writes); assertEquals(1, b.reads)
        val job = TagJob(JobKind.Write, writes = true) { _, _ -> null }
        assertTrue(BenchState.Failed(job, Problem.Refused, true).repeatsOnTouch); assertFalse(BenchState.Failed(job, Problem.Refused, false).repeatsOnTouch)
        assertFalse(BenchState.Failed(job, Problem.Locked, true).repeatsOnTouch); assertFalse(BenchState.Failed(TagJob(JobKind.Read) { _, _ -> null }, Problem.CheckFailed, true).repeatsOnTouch)
    }

    @Test fun `a freshly written tag is not read while it is still there`() = runTest {
        val b = Bench(this); val tag = studio()
        b.write(text); b.report(tag, 0); b.report(tag, 1_400)
        assertTrue(b.state is BenchState.Done); assertEquals(0, b.reads)
        // Closing the result does not wake it either.
        b.bench.cancel(); b.report(tag, 2_800)
        assertEquals(BenchState.Idle, b.state); assertEquals(0, b.reads)
        b.report(tag, 6_000); assertEquals(1, b.reads)
        b.report(tag, 7_400); assertEquals("reading rests too", 1, b.reads)
    }

    @Test fun `phone as a tag answers like a type 4 tag`() {
        val message = NdefCodec.encode(List(3) { TextRecord.encode("card $it ".repeat(30)) })
        val e = Type4Emulator(message)
        fun send(hex: String) = e.answer(hex.hexToBytesOrNull()!!).toHex()
        assertEquals("6A82", send("00A4040007A000000003101000"))
        assertEquals("9000", send("00A4040007D276000085010100"))
        assertEquals("9000", send("00A4000C02E103"))
        assertTrue(send("00B000000F").startsWith("000F2000FF00FF0406E104"))
        assertEquals("9000", send("00A4000C02E104"))
        val size = send("00B0000002").take(4).toInt(16)
        assertEquals(message.size, size)
        var read = ByteArray(0)
        while (read.size < size) {
            val at = read.size + 2
            val a = e.answer(byteArrayOf(0, 0xB0.toByte(), (at shr 8).toByte(), at.toByte(), minOf(250, size - read.size).toByte()))
            read += a.copyOf(a.size - 2)
        }
        assertArrayEquals(message, read); assertTrue(e.finished)
        assertEquals("6D00", send("00D6000001FF"))
        for (n in 0..6) e.answer(ByteArray(n))
    }
}
