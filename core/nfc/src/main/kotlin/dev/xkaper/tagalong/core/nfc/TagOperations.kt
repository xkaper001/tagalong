package dev.xkaper.tagalong.core.nfc

import dev.xkaper.tagalong.core.chips.*
import dev.xkaper.tagalong.core.ndef.NdefCodec
import dev.xkaper.tagalong.core.ndef.NdefFormatException
import dev.xkaper.tagalong.core.ndef.NdefRecord
import dev.xkaper.tagalong.core.ndef.TagSize
import dev.xkaper.tagalong.core.ndef.Tlv
import dev.xkaper.tagalong.core.ndef.UriRecord
import dev.xkaper.tagalong.core.ndef.u

sealed interface TagProgress {
    data class Found(val chip: ChipModel) : TagProgress
    data class ReadingRecord(val chip: ChipModel, val record: Int, val of: Int, val fraction: Float) : TagProgress
    data class Writing(val fraction: Float) : TagProgress
    data object Checking : TagProgress
}

enum class Problem {
    TooLarge, Locked, PasswordNeeded, WrongPassword, Unsupported, SetupLocked, DifferentChip, CheckFailed, NoKey, Refused, NothingToRead,
    /** The old content could not be kept, so nothing was changed. */
    CopyFailed,
    /** The content was written but could not be checked, so the asked lock was left out. A lock is for good. */
    NotLocked,
}

class TagProblemException(val problem: Problem, val detail: Int = 0) : Exception(problem.name)

/** What a write came to. [checked] is false when the tag took the content but could not be read back reliably. */
class Written(val bytes: Int, val checked: Boolean)

/** What to write, with the known password of this tag if there is one. */
class WriteOptions(val check: Boolean = true, val lockAfter: Boolean = false, val password: ByteArray? = null)

/**
 * Everything the app does to a tag. Works on any [TagSession], so the simulated tag runs the same code.
 * Every function may throw [TagLostException] when the tag moves.
 */
class TagOperations(
    private val session: TagSession,
    private val now: () -> Long = System::currentTimeMillis,
    private val progress: (TagProgress) -> Unit = {},
) {
    /** True as soon as any byte on the tag may have changed. Decides which "it moved" message is honest. */
    var changedSomething = false
        private set

    /** What went on the tag through Android's own record access. From then on that access may read old content. */
    private var sentThroughAndroid: List<NdefRecord>? = null

    // ---- Identify and read ----

    suspend fun identify(): ChipModel {
        val id = session.identity
        var version: ByteArray? = null
        try {
            if (Tech.IsoDep in id.techs) {
                // First frame of GetVersion in ISO wrapping (NXP AN10833). Answers end with 91 AF when more follows.
                val a = session.transceive(byteArrayOf(0x90.toByte(), 0x60, 0, 0, 0))
                if (a.size == 9 && a[7].u() == 0x91 && a[8].u() == 0xAF) version = a.copyOf(7)
            } else if (Tech.NfcA in id.techs && id.sak == 0 && Tech.MifareClassic !in id.techs) {
                version = session.transceive(NtagCommands.getVersion())
            }
        } catch (_: TagRefusedException) {
            session.reconnect()
        }
        return ChipIdentifier.identify(id, version).also { progress(TagProgress.Found(it)) }
    }

    suspend fun read(password: ByteArray? = null, keys: List<SectorKeyValue> = emptyList()): TagSnapshot {
        val chip = identify()
        val layout = chip.layout
        return when {
            layout != null -> readPages(chip, layout, password)
            chip.family == ChipFamily.Classic && session.classic != null && session.ndef?.formatted != true -> readClassic(chip, keys)
            else -> readWithAndroid(chip)
        }
    }

    private suspend fun readPages(chip: ChipModel, layout: Type2Layout, password: ByteArray?): TagSnapshot {
        if (password != null) try { authenticate(password) } catch (_: TagProblemException) { session.reconnect() }
        val memory = ByteArray(layout.totalBytes)
        val unread = HashSet<Int>()
        var done = 0
        var refused = false
        for (range in NtagCommands.fastReadRanges(0, layout.totalPages - 1, session.maxTransceive)) {
            if (refused) { unread += range; continue }
            try {
                val data = session.transceive(NtagCommands.fastRead(range.first, range.last))
                if (data.size != range.count() * 4) throw TagRefusedException("Short answer")
                data.copyInto(memory, range.first * 4)
                done = range.last + 1
            } catch (_: TagRefusedException) {
                // Part of this range is behind a password. Find the last open page one at a time.
                session.reconnect()
                refused = true
                var page = range.first
                while (page <= range.last) {
                    val open = try { session.transceive(NtagCommands.fastRead(page, page)) } catch (_: TagRefusedException) { session.reconnect(); null }
                    if (open == null || open.size != 4) break
                    open.copyInto(memory, page * 4)
                    page++
                }
                unread += page..range.last
            }
            reportRecords(chip, layout, memory, done)
        }
        val dump = TagDump(chip, memory, 4, unread, session.identity.uid)

        val config = if (layout.cfg1 in unread) null else ChipConfig(dump.unit(layout.cfg0), dump.unit(layout.cfg1))
        val lock = ProtectionPlans.lockState(layout, dump.unit(2), layout.dynamicLockPage?.takeIf { it !in unread }?.let(dump::unit))
        // Some tags hide only their setup pages. Their content is still open.
        val access = if (unread.any { it in layout.firstUserPage..layout.lastUserPage }) Access.PasswordToRead
        else accessOf(lock, config?.passwordActive(layout) == true, config?.readsNeedPassword == true)

        var taps: Int? = null
        if (chip.hasTapCounter && config?.counterEnabled != false) taps = ask(NtagCommands.readCounter())?.let(NtagCommands::parseCounter)
        val signature = if (chip.hasSignature) ask(NtagCommands.readSignature())?.takeIf { it.size == 32 } else null

        val user = dump.userMemory!!
        var broken = false
        var records = emptyList<NdefRecord>()
        var used = 0
        if (unread.none { it in layout.firstUserPage..layout.lastUserPage }) try {
            Tlv.find(user)?.let { found ->
                records = NdefCodec.parse(found.message)
                used = if (records.isEmpty()) 0 else found.usedBytes
            }
        } catch (_: NdefFormatException) { broken = true }
        return TagSnapshot(session.identity.uid, chip, records, used, layout.userBytes, access, dump, taps, signature, broken, readAt = now())
    }

    /** Counts whole records in the bytes read so far. The total is unknown until the message is complete. */
    private fun reportRecords(chip: ChipModel, layout: Type2Layout, memory: ByteArray, pages: Int) {
        val total = try { Tlv.find(memory.copyOfRange(16, (layout.lastUserPage + 1) * 4))?.let { NdefCodec.parse(it.message).size } } catch (_: NdefFormatException) { null } ?: 0
        val fraction = pages.toFloat() / layout.totalPages
        progress(TagProgress.ReadingRecord(chip, total.coerceAtMost(maxOf(1, (total * fraction + 0.5f).toInt())), total, fraction))
    }

    private suspend fun ask(command: ByteArray): ByteArray? = try { session.transceive(command) } catch (_: TagRefusedException) { session.reconnect(); null }

    private suspend fun readWithAndroid(chip: ChipModel): TagSnapshot {
        val access = session.ndef
        var broken = false
        val sent = sentThroughAndroid
        val raw = if (sent != null) readRaw() else null
        val records = try {
            when {
                raw != null -> raw.records()
                // Not readable for sure any more. The write went through, so what was sent is the best answer.
                sent != null -> sent
                else -> access?.takeIf { it.formatted }?.read()?.let(NdefCodec::parse).orEmpty()
            }
        } catch (_: NdefFormatException) { broken = true; emptyList() }
        val used = records.sumOf { it.encodedSize }
        progress(TagProgress.ReadingRecord(chip, records.size, records.size, 1f))
        return TagSnapshot(
            session.identity.uid, chip, records, used, access?.maxSize?.takeIf { it > 0 } ?: raw?.memory?.size,
            when { access == null -> Access.Unknown; access.writable -> Access.Open; else -> Access.ReadOnly },
            unreadableContent = broken, readAt = now(),
        )
    }

    /** User memory of a Type 2 tag without a page map, as far as it was needed. */
    private class RawContent(val memory: ByteArray, private val found: Tlv.Found?) {
        fun records(): List<NdefRecord> = (found ?: Tlv.find(memory))?.let { NdefCodec.parse(it.message) }.orEmpty()
    }

    /**
     * Reads the message of a Type 2 tag with the plain READ command, which every such tag has to know, so nothing Android
     * remembers gets in the way. Null when this tag is of another type or cannot be read for sure in this way.
     */
    private suspend fun readRaw(): RawContent? {
        val id = session.identity
        if (Tech.NfcA !in id.techs || id.sak != 0 || Tech.IsoDep in id.techs || Tech.MifareClassic in id.techs) return null
        suspend fun four(page: Int) = ask(NtagCommands.read(page))?.takeIf { it.size == 16 }
        // Page 3 says how much room there is, in units of 8 bytes (NFC Forum Type 2 Tag).
        val container = four(3) ?: return null
        if (container[0].u() != CC_MAGIC) return null
        val size = container[2].u() * 8
        var memory = ByteArray(0)
        while (memory.size < size) {
            val page = 4 + memory.size / 4
            // Pages past FF need another command, which differs by chip.
            if (page > 0xFC) return null
            memory = (memory + (four(page) ?: return null)).let { if (it.size > size) it.copyOf(size) else it }
            val found = try { Tlv.find(memory) } catch (_: NdefFormatException) { null } ?: continue
            return if (Tlv.hasReserved(found.prefix, 16 + found.messageOffset, 16 + found.messageOffset + found.message.size)) null else RawContent(memory, found)
        }
        return RawContent(memory, null)
    }

    /** Reads the sectors the user has keys for. Others stay marked as unread. */
    private suspend fun readClassic(chip: ChipModel, keys: List<SectorKeyValue>): TagSnapshot {
        val classic = session.classic!!
        val blocks = (0 until classic.sectorCount).sumOf { ClassicLayout.blocksInSector(it) }
        val memory = ByteArray(blocks * 16)
        val unread = HashSet<Int>()
        for (sector in 0 until classic.sectorCount) {
            val range = ClassicLayout.firstBlock(sector).let { it until it + ClassicLayout.blocksInSector(sector) }
            val open = keys.filter { sector in it.sectors }.any { classic.authenticate(sector, it.key, it.isKeyB) }
            for (block in range) try {
                if (open) classic.readBlock(block).copyInto(memory, block * 16, 0, 16) else unread += block
            } catch (_: TagRefusedException) { unread += block }
            progress(TagProgress.ReadingRecord(chip, 0, 0, (sector + 1f) / classic.sectorCount))
        }
        val dump = TagDump(chip, memory, 16, unread, session.identity.uid)
        return TagSnapshot(session.identity.uid, chip, emptyList(), 0, null, Access.Unknown, dump, readAt = now())
    }

    /** Which sectors open with the user's own keys. */
    suspend fun openSectors(keys: List<SectorKeyValue>): Set<Int> {
        val classic = session.classic ?: throw TagProblemException(Problem.Unsupported)
        return (0 until classic.sectorCount).filter { s -> keys.filter { s in it.sectors }.any { classic.authenticate(s, it.key, it.isKeyB) } }.toSet()
    }

    // ---- Write ----

    /** Writes a message. */
    suspend fun write(records: List<NdefRecord>, options: WriteOptions = WriteOptions()): Written {
        val chip = identify()
        val message = NdefCodec.encode(records)
        val layout = chip.layout ?: return writeWithAndroid(records, message, options)
        val head = prepare(chip, layout, options.password)
        turnOffMirror(chip, layout, head)
        val image = Tlv.wrap(message, head.prefix)
        if (image.size > layout.userBytes) throw TagProblemException(Problem.TooLarge, image.size)
        writeImage(layout, image, head.prefix.size)
        if (options.check) {
            progress(TagProgress.Checking)
            if (!readBack(layout.firstUserPage, image.size).contentEquals(image)) throw TagProblemException(Problem.CheckFailed)
        }
        if (options.lockAfter) lockPages(layout)
        return Written(if (records.isEmpty()) 0 else image.size, options.check)
    }

    private suspend fun writeWithAndroid(records: List<NdefRecord>, message: ByteArray, options: WriteOptions): Written {
        val access = session.ndef ?: throw TagProblemException(Problem.Unsupported)
        if (access.formatted) {
            if (!access.writable) throw TagProblemException(Problem.Locked)
            if (message.size > access.maxSize) throw TagProblemException(Problem.TooLarge, message.size)
        }
        changedSomething = true
        progress(TagProgress.Writing(0.5f))
        access.write(message)
        sentThroughAndroid = records
        val checked = options.check && checkWithAndroid(access, records, message)
        // Once written, the next touch finds the same size, which is what Android needs to read it back for sure.
        if (options.lockAfter && options.check && !checked) throw TagProblemException(Problem.NotLocked)
        if (options.lockAfter) { if (!access.canLock) throw TagProblemException(Problem.Unsupported); access.lock() }
        return Written(message.size, checked)
    }

    /** True when the tag holds [records] for sure, false when it cannot be told. Throws only when it holds something else for sure. */
    private suspend fun checkWithAndroid(access: NdefAccess, records: List<NdefRecord>, message: ByteArray): Boolean {
        progress(TagProgress.Checking)
        readRaw()?.let { raw ->
            val back = try { raw.records() } catch (_: NdefFormatException) { null }
            if (back != records) throw TagProblemException(Problem.CheckFailed)
            return true
        }
        var answered = true
        val back = try { access.read()?.let(NdefCodec::parse).also { answered = it != null } } catch (_: NdefFormatException) { null } catch (_: TagRefusedException) { session.reconnect(); answered = false; null }
        if (answered && back == records) return true
        // Android read the right number of bytes only when the size stayed the same.
        if (answered && access.foundSize == message.size) throw TagProblemException(Problem.CheckFailed)
        return false
    }

    private class Head(val prefix: ByteArray, val config: ChipConfig?)

    /** Checks locks, logs in when needed and makes sure the capability container is there. */
    private suspend fun prepare(chip: ChipModel, layout: Type2Layout, password: ByteArray?): Head {
        val config = loginIfNeeded(layout, password)
        val first = readBack(0, 16)
        val dynamic = layout.dynamicLockPage?.let { readBack(it, 4) }
        if (ProtectionPlans.lockState(layout, first.copyOfRange(8, 12), dynamic) != LockState.Open) throw TagProblemException(Problem.Locked)
        if (first[12].u() != CC_MAGIC) {
            // Page 3 is one-time programmable. Only an empty one can become an NDEF tag.
            if (first.copyOfRange(12, 16).any { it != 0.toByte() }) throw TagProblemException(Problem.Unsupported)
            writePage(3, capabilityContainer(chip))
        } else if (first[15].u() and 0x0F != 0) throw TagProblemException(Problem.Locked)
        val prefix = Tlv.keepablePrefix(readBack(layout.firstUserPage, 48.coerceAtMost(layout.userBytes)))
        return Head(prefix, config)
    }

    /**
     * Reads the setup pages and logs in when a password is active. Null when the setup cannot be read.
     */
    private suspend fun loginIfNeeded(layout: Type2Layout, password: ByteArray?): ChipConfig? {
        suspend fun config() = readBack(layout.cfg0, 8).let { ChipConfig(it.copyOf(4), it.copyOfRange(4, 8)) }
        val before = try { config() } catch (_: TagRefusedException) { session.reconnect(); null }
        if (before != null && !before.passwordActive(layout)) return before
        if (password == null) {
            if (before != null || ask(NtagCommands.fastRead(layout.lastUserPage, layout.lastUserPage)) == null) throw TagProblemException(Problem.PasswordNeeded)
            return null // Only the setup is hidden. A protected page will still refuse the write.
        }
        authenticate(password)
        return before ?: config()
    }

    private suspend fun authenticate(password: ByteArray): ByteArray {
        val pack = try { session.transceive(NtagCommands.passwordAuth(password)) } catch (_: TagRefusedException) {
            session.reconnect(); throw TagProblemException(Problem.WrongPassword)
        }
        if (pack.size != 2) { session.reconnect(); throw TagProblemException(Problem.WrongPassword) }
        return pack
    }

    /** An old mirror would print the serial over new content, so a plain write switches it off. */
    private suspend fun turnOffMirror(chip: ChipModel, layout: Type2Layout, head: Head) {
        val c = head.config ?: return
        if (!chip.hasTapCounter || c.mirrorMode == 0 || c.mirrorPage <= 3) return
        if (c.configLocked) throw TagProblemException(Problem.SetupLocked)
        MirrorPlan.config(layout, c, Mirror.None, 0).forEach { writePage(it.page, it.data) }
    }

    /**
     * The size byte is written as 0 first and with its real value last. If the tag moves in between,
     * other phones see an empty tag and not half a message.
     */
    private suspend fun writeImage(layout: Type2Layout, image: ByteArray, prefixSize: Int) {
        val padded = image.copyOf((image.size + 3) / 4 * 4)
        val sizeIndex = prefixSize + 1
        val sizePage = sizeIndex / 4
        val pages = padded.size / 4
        fun page(i: Int) = padded.copyOfRange(i * 4, i * 4 + 4)
        writePage(layout.firstUserPage + sizePage, page(sizePage).also { it[sizeIndex % 4] = 0 })
        for (i in 0 until pages) {
            if (i != sizePage) writePage(layout.firstUserPage + i, page(i))
            progress(TagProgress.Writing((i + 1f) / (pages + 1)))
        }
        writePage(layout.firstUserPage + sizePage, page(sizePage))
    }

    private suspend fun writePage(page: Int, data: ByteArray) {
        changedSomething = true
        val answer = session.transceive(NtagCommands.write(page, data))
        // Some phones hand back the 4 bit answer. A is yes, everything else is no.
        if (answer.size == 1 && answer[0].u() and 0x0F != 0x0A) throw TagRefusedException()
    }

    private suspend fun readBack(startPage: Int, size: Int): ByteArray {
        val end = startPage + (size + 3) / 4 - 1
        var out = ByteArray(0)
        for (r in NtagCommands.fastReadRanges(startPage, end, session.maxTransceive)) out += session.transceive(NtagCommands.fastRead(r.first, r.last))
        if (out.size < size) throw TagRefusedException("Short answer")
        return out.copyOf(size)
    }

    // ---- Erase, format, wipe ----

    suspend fun erase(password: ByteArray? = null): Written = write(emptyList(), WriteOptions(password = password))

    /** Sets every user page to 00, then leaves an empty message so the tag stays usable. */
    suspend fun wipe(password: ByteArray? = null) {
        val chip = identify()
        val layout = chip.layout ?: throw TagProblemException(Problem.Unsupported)
        val head = prepare(chip, layout, password)
        turnOffMirror(chip, layout, head)
        writePages((layout.firstUserPage..layout.lastUserPage).map { PageWrite(it, ByteArray(4)) })
        writePage(layout.firstUserPage, byteArrayOf(3, 0, 0xFE.toByte(), 0))
        progress(TagProgress.Checking)
        val back = readBack(layout.firstUserPage, layout.userBytes)
        if (back[0].u() != 3 || back.drop(3).any { it != 0.toByte() }) throw TagProblemException(Problem.CheckFailed)
    }

    private suspend fun writePages(writes: List<PageWrite>) = writes.forEachIndexed { i, w ->
        writePage(w.page, w.data)
        progress(TagProgress.Writing((i + 1f) / writes.size))
    }

    // ---- Copy, restore, edit ----

    /** Writes data pages from a dump. The serial number, locks and setup of the target stay its own. */
    suspend fun restore(dump: TagDump, options: WriteOptions = WriteOptions(), expectUid: ByteArray? = null) {
        if (expectUid != null && !expectUid.contentEquals(session.identity.uid)) throw TagProblemException(Problem.DifferentChip)
        val chip = identify()
        val layout = chip.layout ?: throw TagProblemException(Problem.Unsupported)
        val writes = RestorePlan.writes(dump, chip) ?: throw TagProblemException(Problem.DifferentChip)
        turnOffMirror(chip, layout, prepare(chip, layout, options.password))
        writePages(writes)
        if (options.check) {
            progress(TagProgress.Checking)
            val back = readBack(layout.firstUserPage, layout.userBytes)
            if (writes.any { w -> !back.copyOfRange((w.page - layout.firstUserPage) * 4, (w.page - layout.firstUserPage) * 4 + 4).contentEquals(w.data) })
                throw TagProblemException(Problem.CheckFailed)
        }
        if (options.lockAfter) lockPages(layout)
    }

    /** Changes single pages. Pages outside user memory need [allowSetupPages], which the app only sets after its own warning. */
    suspend fun editPages(edits: List<PageWrite>, uid: ByteArray, password: ByteArray?, allowSetupPages: Boolean) {
        if (!uid.contentEquals(session.identity.uid)) throw TagProblemException(Problem.DifferentChip)
        val layout = identify().layout ?: throw TagProblemException(Problem.Unsupported)
        if (!allowSetupPages && edits.any { it.page !in layout.firstUserPage..layout.lastUserPage }) throw TagProblemException(Problem.Refused)
        loginIfNeeded(layout, password)
        writePages(edits)
        progress(TagProgress.Checking)
        for (e in edits.filter { it.page in layout.firstUserPage..layout.lastUserPage })
            if (!readBack(e.page, 4).contentEquals(e.data)) throw TagProblemException(Problem.CheckFailed)
    }

    // ---- Protect ----

    suspend fun setPassword(password: ByteArray, pack: ByteArray, fromPage: Int, hideContent: Boolean, stopAfterTries: Int, oldPassword: ByteArray?) {
        val layout = identify().layout ?: throw TagProblemException(Problem.Unsupported)
        val config = loginIfNeeded(layout, oldPassword) ?: throw TagProblemException(Problem.Unsupported)
        if (config.configLocked) throw TagProblemException(Problem.SetupLocked)
        writePages(ProtectionPlans.setPassword(layout, config, password, pack, fromPage, hideContent, stopAfterTries))
        progress(TagProgress.Checking)
        // Prove that the new password works while the tag is still here.
        session.reconnect()
        if (!authenticate(password).contentEquals(pack)) throw TagProblemException(Problem.CheckFailed)
    }

    suspend fun removePassword(password: ByteArray) {
        val layout = identify().layout ?: throw TagProblemException(Problem.Unsupported)
        val config = loginIfNeeded(layout, password) ?: throw TagProblemException(Problem.Unsupported)
        if (config.configLocked) throw TagProblemException(Problem.SetupLocked)
        writePages(ProtectionPlans.removePassword(layout, config))
        progress(TagProgress.Checking)
        session.reconnect()
        val after = readBack(layout.cfg0, 4)
        if (after[3].u() != 0xFF) throw TagProblemException(Problem.CheckFailed)
    }

    /** Cannot be undone. */
    suspend fun lockForGood(password: ByteArray? = null) {
        val chip = identify()
        val layout = chip.layout
        if (layout == null) {
            val access = session.ndef?.takeIf { it.canLock && it.formatted } ?: throw TagProblemException(Problem.Unsupported)
            changedSomething = true
            access.lock()
            return
        }
        loginIfNeeded(layout, password)
        lockPages(layout)
    }

    private suspend fun lockPages(layout: Type2Layout) {
        writePages(ProtectionPlans.lockForGood(layout))
        progress(TagProgress.Checking)
        session.reconnect()
        val page2 = try { readBack(2, 4) } catch (_: TagRefusedException) { session.reconnect(); return }
        val dynamic = layout.dynamicLockPage?.let { try { readBack(it, 4) } catch (_: TagRefusedException) { session.reconnect(); null } }
        if (dynamic == null && layout.dynamicLockPage != null) return // Hidden behind the password, cannot be read back.
        if (ProtectionPlans.lockState(layout, page2, dynamic) != LockState.Locked) throw TagProblemException(Problem.CheckFailed)
    }

    // ---- Links that change on every tap ----

    /** Writes [url] followed by the serial, the tap count or both, which the chip fills in by itself. */
    suspend fun writeMirroredLink(url: String, mirror: Mirror, password: ByteArray? = null) {
        val chip = identify()
        val layout = chip.layout?.takeIf { chip.hasTapCounter } ?: throw TagProblemException(Problem.Unsupported)
        val head = prepare(chip, layout, password)
        val config = head.config ?: throw TagProblemException(Problem.Unsupported)
        if (config.configLocked) throw TagProblemException(Problem.SetupLocked)
        turnOffMirror(chip, layout, head)
        val record = UriRecord.encode(url + MirrorPlan.placeholder(mirror))
        val image = Tlv.wrap(NdefCodec.encode(listOf(record)), head.prefix)
        if (image.size > layout.userBytes) throw TagProblemException(Problem.TooLarge, TagSize.usedBytes(listOf(record)))
        val offset = MirrorPlan.offsetInImage(image, mirror) ?: throw TagProblemException(Problem.Unsupported)
        writeImage(layout, image, head.prefix.size)
        writePages(MirrorPlan.config(layout, config, mirror, offset))
        progress(TagProgress.Checking)
        session.reconnect()
        if (password != null) loginIfNeeded(layout, password)
        val back = readBack(layout.firstUserPage, image.size)
        val start = back.copyOf(offset).contentEquals(image.copyOf(offset))
        val serialOk = mirror == Mirror.Counter ||
            back.copyOfRange(offset, offset + 14).decodeToString() == MirrorPlan.preview(Mirror.Serial, session.identity.uid, 0)
        if (!start || !serialOk) throw TagProblemException(Problem.CheckFailed)
    }

    /** Switches the chip's own tap counter on. It cannot be set or reset. */
    suspend fun enableCounter(password: ByteArray? = null) {
        val chip = identify()
        val layout = chip.layout?.takeIf { chip.hasTapCounter } ?: throw TagProblemException(Problem.Unsupported)
        val config = loginIfNeeded(layout, password) ?: throw TagProblemException(Problem.Unsupported)
        if (config.configLocked) throw TagProblemException(Problem.SetupLocked)
        writePage(layout.cfg1, config.cfg1.copyOf().also { it[0] = (it[0].u() or ChipConfig.NFC_CNT_EN).toByte() })
    }

    /** One command for the console. */
    suspend fun raw(command: ByteArray): ByteArray = try { session.transceive(command) } catch (e: TagRefusedException) { session.reconnect(); throw e }

    /** Last trips from Japanese transit cards. Null when the card keeps them private. */
    suspend fun readTransit(): JapanTransit.Card? {
        if (session.felicaSystemCode != JapanTransit.SYSTEM_CODE) return null
        val blocks = ArrayList<ByteArray>()
        for (first in 0 until 20 step 4) {
            val answer = try { session.transceive(JapanTransit.readHistory(session.identity.uid, first, 4)) } catch (_: TagRefusedException) { session.reconnect(); break }
            blocks += JapanTransit.parseAnswer(answer) ?: break
        }
        return JapanTransit.parse(blocks)
    }

    companion object {
        private const val CC_MAGIC = 0xE1

        /** NFC Forum Type 2 Tag: magic E1, version 1.0, size in units of 8 bytes, open access. NTAG21x values are data sheet table 4. */
        fun capabilityContainer(chip: ChipModel): ByteArray {
            val size = when (chip.original) { ChipModel.Ntag215 -> 0x3E; ChipModel.Ntag216 -> 0x6D; else -> chip.layout!!.userBytes / 8 }
            return byteArrayOf(0xE1.toByte(), 0x10, size.toByte(), 0)
        }
    }
}

/** A sector key the user typed or imported. */
class SectorKeyValue(val key: ByteArray, val isKeyB: Boolean, val sectors: Set<Int>)
