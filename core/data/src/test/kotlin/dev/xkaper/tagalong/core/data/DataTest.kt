package dev.xkaper.tagalong.core.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import dev.xkaper.tagalong.core.chips.ChipModel
import dev.xkaper.tagalong.core.ndef.*
import dev.xkaper.tagalong.core.nfc.*
import dev.xkaper.tagalong.core.tasks.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class DataTest {
    private val context = RuntimeEnvironment.getApplication()
    private val file = File(context.cacheDir, "test-${System.nanoTime()}.db")
    private val vault = AesVault { SecretKeySpec(ByteArray(32) { it.toByte() }, "AES") }
    private lateinit var db: TagalongDatabase
    private lateinit var library: Library
    private lateinit var secrets: Secrets
    private lateinit var backup: Backup

    @Before fun open() {
        db = Room.databaseBuilder(context, TagalongDatabase::class.java, file.path).addMigrations(*TagalongDatabase.migrations).allowMainThreadQueries().build()
        library = Library(db.dao(), vault); secrets = Secrets(db.dao(), vault); backup = Backup(db.dao(), vault, library, secrets)
    }
    @After fun close() { db.close() }

    private val wifi = Draft.of(RecordType.Wifi, FieldId.Network to "Fern Guest", FieldId.Password to "grow-more-9471", FieldId.Security to WifiSecurity.WPA2)
    private suspend fun snapshot(uid: String = "04A23B1A5C6F80", vararg drafts: Draft): TagSnapshot {
        val tag = FakeTag(ChipModel.Ntag215, uid.hexToBytesOrNull()!!)
        TagOperations(FakeTagSession(tag)).write(drafts.map(RecordCodec::encode))
        return TagOperations(FakeTagSession(tag)).read()
    }
    private fun raw(): String { db.query("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }; return file.readBytes().toString(Charsets.ISO_8859_1) }

    @Test fun `library survives a restart and secrets are encrypted on disk`() = runBlocking {
        val id = library.save(snapshot(drafts = arrayOf(wifi)), "Sticker")
        library.remember(HistoryAction.Read, snapshot(drafts = arrayOf(wifi)))
        library.saveDump("a.bin", snapshot(drafts = arrayOf(wifi)).dump!!)
        library.saveTask(TaskDef("t", "Home", listOf(Step.Action("join_wifi", mapOf("ssid" to "x", "password" to "grow-more-9471")))))
        secrets.addKey("Lockers", "A1B2C3D4E5F6".hexToBytesOrNull()!!, false, setOf(8, 9))
        secrets.rememberPassword(byteArrayOf(4, 1), "frog".encodeToByteArray())
        val disk = raw()
        assertTrue("Fern Guest" in disk)
        for (s in listOf("grow-more", "frog", "A1B2C3D4E5F6", "A1B2C3D4E5F6".hexToBytesOrNull()!!.toString(Charsets.ISO_8859_1), "grow-more-9471".encodeToByteArray().toHex())) assertFalse(s, s in disk)
        db.close(); open()
        assertEquals("grow-more-9471", RecordCodec.decode(library.load(id)!!.records[0])!![FieldId.Password])
        assertEquals("frog", secrets.passwordFor(byteArrayOf(4, 1))!!.decodeToString())
        assertEquals(setOf(8, 9), secrets.keys.first()[0].sectors)
        assertEquals(1, library.history.first().size)
    }

    @Test fun `saving the same tag again keeps its name and group`() = runBlocking {
        val g = library.addGroup("Boxes")
        val id = library.save(snapshot(drafts = arrayOf(wifi)), "Mine", g)
        assertEquals(id, library.save(snapshot(drafts = arrayOf(Draft.of(RecordType.Link, FieldId.Url to "https://a.example")))))
        val t = library.tag(id)!!
        assertEquals("Mine", t.name); assertEquals(g, t.groupId); assertEquals(RecordType.Link, t.mainType)
        assertEquals(1, library.groups.first()[0].count)
        library.deleteGroup(g); assertNull(library.tag(id)!!.groupId)
    }

    @Test fun `a plain backup holds no secrets and a locked one brings them back`() = runBlocking {
        library.save(snapshot(drafts = arrayOf(wifi)), "Sticker", library.addGroup("G"))
        library.saveCard(null, "Guest", "", listOf(RecordCodec.encode(wifi)))
        library.saveDump("d", snapshot(drafts = arrayOf(wifi)).dump!!)
        library.saveTask(TaskDef("t", "Home", listOf(Step.If(Condition.Days(setOf(1)), listOf(Step.Action("join_wifi", mapOf("ssid" to "x", "password" to "grow-more-9471")))))))
        secrets.addKey("K", "A1B2C3D4E5F6".hexToBytesOrNull()!!, true, setOf(1)); secrets.rememberPassword(byteArrayOf(4), "frog".encodeToByteArray())
        val plain = backup.export(null)
        val text = plain.bytes.decodeToString()
        assertEquals(1, plain.dumpsLeftOut)
        for (s in listOf("grow-more", "grow-more-9471".encodeToByteArray().toHex(), "A1B2C3D4E5F6", "frog".encodeToByteArray().toHex())) assertFalse(s, s in text)
        val locked = backup.export("open sesame").bytes
        assertFalse("Sticker" in locked.toString(Charsets.ISO_8859_1))
        db.clearAllTables()
        assertEquals(ImportResult.NeedsPassword, backup.import(locked, null))
        assertEquals(ImportResult.WrongPassword, backup.import(locked, "nope"))
        assertEquals(ImportResult.NotABackup, backup.import("{}".encodeToByteArray().copyOf(1), null))
        assertEquals(ImportResult.Done(1, 1, 1, 1), backup.import(locked, "open sesame"))
        val t = library.tags.first()[0]
        assertEquals("Sticker", t.name); assertNotNull(t.groupId)
        assertEquals("grow-more-9471", RecordCodec.decode(library.load(t.id)!!.records[0])!![FieldId.Password])
        assertEquals("frog", secrets.passwordFor(byteArrayOf(4))!!.decodeToString())
        assertEquals(ImportResult.Done(1, 0, 1, 0), backup.import(locked, "open sesame"))
    }

    @Test fun `tampered data does not open`() {
        val s = vault.seal(byteArrayOf(1, 2, 3)); s[s.size - 1] = (s.last() + 1).toByte()
        assertNull(vault.open(s)); assertNull(vault.open(ByteArray(3)))
    }

    @Test fun `webhook shows exactly what is sent, only over https, and retries`() = runBlocking {
        val s = snapshot(drafts = arrayOf(wifi))
        val post = WebRequest.forScan("https://a.example/x", "POST", s.uid, "NTAG215", 212, 3)
        assertEquals("{\n  \"serial\": \"04A23B1A5C6F80\",\n  \"chip\": \"NTAG215\",\n  \"taps\": 212,\n  \"records\": 3\n}", post.body)
        assertEquals("https://a.example/x?serial=04A23B1A5C6F80&chip=NTAG215&records=3", WebRequest.forScan("https://a.example/x", "GET", s.uid, "NTAG215", null, 3).url)
        for (bad in listOf("http://a.example", "a.example", "https://", "file:///x", "https://u:p@a.example", "javascript:x")) assertFalse(bad, WebRequest.isAllowed(bad))
        var answer: Int? = null; var scheduled = 0; val sent = ArrayList<WebRequest>()
        val q = WebhookQueue(db.dao(), vault, { sent += it; WebResult(answer, 5) }, { scheduled++ })
        assertFalse(q.send(post).ok); assertEquals(1, scheduled)
        assertEquals(WebhookState.Waiting, q.items.first()[0].state)
        answer = 500; assertTrue(q.runAll()); answer = 200; assertFalse(q.runAll())
        assertEquals(WebhookState.Sent, q.items.first()[0].state); assertEquals(3, sent.size); assertTrue(sent.all { it == post })
        answer = 404; q.send(post); assertEquals(WebhookState.Failed, q.items.first()[0].state)
        q.send(post.copy(url = "http://a.example")); assertEquals(4, sent.size)
        answer = null; q.enqueue(post); repeat(WebhookQueue.MAX_TRIES) { q.runAll() }; assertEquals(WebhookState.Failed, q.items.first()[0].state)
    }

    @Test fun `a scan is named, noted, saved and sent as the settings say`() = runBlocking {
        val settings = SettingsStore(PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO)) { File(context.cacheDir, "s${System.nanoTime()}.preferences_pb") })
        val bench = TagWorkbench(CoroutineScope(Dispatchers.Default)); val sent = ArrayList<WebRequest>()
        val q = WebhookQueue(db.dao(), vault, { sent += it; WebResult(200, 1) }, {})
        val desk = ScanDesk(bench, library, secrets, settings, q)
        val tag = FakeTag(ChipModel.Ntag213, "04A23B1A5C6F81".hexToBytesOrNull()!!); TagOperations(FakeTagSession(tag)).write(listOf(RecordCodec.encode(wifi)))
        suspend fun scan() { bench.onTag(FakeTagSession(tag)); withTimeout(5000) { bench.state.first { it is BenchState.Done } } }
        scan()
        assertEquals("Fern Guest", desk.current.value!!.name); assertEquals(0, library.tags.first().size); assertEquals(1, library.history.first().size)
        settings.update { it.copy(scanMode = ScanMode.ReadAndSave, keepScans = false, webhookOn = true, webhookUrl = "https://a.example") }
        scan(); q.runAll()
        assertEquals(1, library.tags.first().size); assertEquals(1, library.history.first().size); assertEquals(1, sent.size)
        assertFalse("grow" in sent[0].body!!)
    }

    private fun desk(lib: Library = library) = ScanDesk(
        TagWorkbench(CoroutineScope(Dispatchers.Default)), lib, secrets, SettingsStore(PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO)) { File(context.cacheDir, "s${System.nanoTime()}.preferences_pb") }),
        WebhookQueue(db.dao(), vault, { WebResult(200, 1) }, {}),
    )
    private val old = listOf(RecordCodec.encode(Draft.of(RecordType.Text, FieldId.Text to "Hello tag two")))
    private val new = listOf(RecordCodec.encode(Draft.of(RecordType.Text, FieldId.Text to "Something else, and quite a bit longer")))
    /** A tag without a page map, so its content is known as records only. */
    private fun touch(tag: FakeTag) = TagOperations(FakeTagSession(tag, look = FakeLook.Unnamed))
    private fun plainTag() = FakeTag(ChipModel.Ntag213, "536C93CD530001".hexToBytesOrNull()!!)

    @Test fun `a backup says what it is and other files are refused`() = runBlocking {
        library.save(snapshot(drafts = arrayOf(wifi)), "Sticker")
        val text = backup.export(null).bytes.decodeToString()
        assertTrue(text, "\"format\":\"tagalong-backup\"" in text)
        db.clearAllTables()
        for (other in listOf("{}", """{"name":"some-package","version":1}""", """{"tasks":["buy milk"],"groups":["home"]}""", text.replace("tagalong-backup", "other-backup")))
            assertEquals(other, ImportResult.NotABackup, backup.import(other.encodeToByteArray(), null))
        assertEquals(0, library.groups.first().size)
        // Files from before the format was written still restore.
        val old = text.replace("\"format\":\"tagalong-backup\",", ""); assertNotEquals(text, old)
        assertEquals(ImportResult.Done(1, 0, 0, 0), backup.import(old.encodeToByteArray(), null))
    }

    @Test fun `a corrected password wins over the one the form started with`() = runBlocking {
        val uid = plainTag().uid; val desk = desk(); val saved = "abcd".encodeToByteArray(); val wrong = "nope".encodeToByteArray(); val right = "good".encodeToByteArray()
        secrets.rememberPassword(uid, saved)
        assertArrayEquals(saved, desk.passwordFor(uid)); assertArrayEquals(wrong, desk.passwordFor(uid, wrong))
        // The tag refused it and the user typed another one. The retry runs the same job, form and all.
        desk.typedPassword = right
        assertArrayEquals(right, desk.passwordFor(uid, wrong))
    }

    @Test fun `a kept copy survives the erase and everything after it`() = runBlocking {
        for (savedBefore in listOf(false, true)) {
            db.clearAllTables()
            val tag = plainTag(); touch(tag).write(old)
            val live = if (savedBefore) library.save(touch(tag).read(), "Mine") else null
            val desk = desk()
            val ops = touch(tag)
            CopyFirst(library, "Hello tag two, before erasing").keep(ops, tag.uid, null)
            ops.erase(); desk.note(HistoryAction.Erase, ops, tag.uid)
            assertTrue(touch(tag).read().blank)

            val copy = library.tags.first().single { it.kept }
            assertEquals("Hello tag two, before erasing", copy.name); assertEquals(old, library.load(copy.id)!!.records)
            // The live entry follows the tag, as it should.
            assertEquals(live, library.tagFor(tag.uid)?.id)
            if (live != null) { assertEquals("Mine", library.tag(live)!!.name); assertTrue(library.load(live)!!.blank) }

            // Reading, saving and changing the tag later leaves the copy alone, also while it is on screen.
            assertTrue(desk.showSaved(copy.id))
            library.save(touch(tag).read())
            touch(tag).let { it.write(new); desk.note(HistoryAction.Write, it, tag.uid) }
            assertEquals(old, desk.current.value!!.snapshot.records); assertTrue(desk.current.value!!.kept)
            assertEquals(new, library.load(library.tagFor(tag.uid)!!.id)!!.records)
            assertEquals(old, library.load(copy.id)!!.records); assertEquals(2, library.tags.first().size)
            // And it can go back on the tag.
            touch(tag).write(library.load(copy.id)!!.records); assertEquals(old, touch(tag).read().records)
        }
    }

    @Test fun `without a copy nothing gets erased`() = runBlocking {
        val broken = object : Vault { override fun seal(plain: ByteArray): ByteArray = error("no key"); override fun open(sealed: ByteArray): ByteArray? = null }
        for (look in listOf(FakeLook.Unnamed, FakeLook.Named)) {
            val tag = plainTag(); touch(tag).write(old)
            val before = tag.memory.copyOf()
            val ops = TagOperations(FakeTagSession(tag, look = look))
            val problem = try { CopyFirst(Library(db.dao(), broken), "x").keep(ops, tag.uid, null); null } catch (e: TagProblemException) { e.problem }
            assertEquals(Problem.CopyFailed, problem); assertFalse(ops.changedSomething); assertArrayEquals(before, tag.memory)
        }
        // Broken content without a dump cannot be kept either.
        val tag = plainTag(); touch(tag).write(old); tag.memory[18] = 0x11
        assertEquals(Problem.CopyFailed, try { CopyFirst(library, "x").keep(touch(tag), tag.uid, null); null } catch (e: TagProblemException) { e.problem })
        assertEquals(0, library.tags.first().size)
    }

    @Test fun `a repeated job keeps one copy`() = runBlocking {
        val tag = plainTag(); touch(tag).write(old)
        val copy = CopyFirst(library, "x")
        copy.keep(touch(tag), tag.uid, null); tag.memory[18] = 0x11 // Half changed, then touched again.
        copy.keep(touch(tag), tag.uid, null)
        assertEquals(1, library.tags.first().size)
        val withDump = CopyFirst(library, "y"); val ops = TagOperations(FakeTagSession(tag)); touch(tag).write(old)
        withDump.keep(ops, tag.uid, null); assertEquals(old, library.loadDump(library.dumps.first().single().id)!!.records())
    }

    @Test fun `history and library hold what was written, not what Android remembers`() = runBlocking {
        for (look in listOf(FakeLook.Unnamed, FakeLook.OtherType)) {
            db.clearAllTables()
            val tag = plainTag(); val desk = desk()
            touch(tag).write(old); library.save(touch(tag).read())
            for (records in listOf(new, old)) {
                val ops = TagOperations(FakeTagSession(tag, look = look))
                ops.write(records); desk.note(HistoryAction.Write, ops, tag.uid)
                assertEquals(look.name, records, library.loadHistory(library.history.first().first().id)!!.records)
                assertEquals(look.name, records, library.load(library.tagFor(tag.uid)!!.id)!!.records)
            }
        }
    }

    @Test fun `kept copies are part of a backup and never mix with the live entry`() = runBlocking {
        val tag = plainTag(); touch(tag).write(listOf(RecordCodec.encode(wifi)))
        library.addKept(touch(tag).read(), "Before erasing"); library.addKept(touch(tag).apply { write(old) }.read(), "Before erasing")
        library.save(touch(tag).apply { erase() }.read(), "Mine")
        val full = backup.export("open sesame").bytes; val plain = backup.export(null).bytes
        assertFalse("grow-more" in plain.decodeToString())
        db.clearAllTables()
        repeat(2) { assertEquals(ImportResult.Done(3, 0, 0, 0), backup.import(full, "open sesame")) }
        backup.import(plain, null)
        val all = library.tags.first()
        assertEquals(1, all.count { !it.kept }); assertEquals("Mine", library.tagFor(tag.uid)!!.name)
        assertEquals(setOf("Fern Guest", "Hello tag two"), all.filter { it.kept }.map { it.summary }.toSet()); assertEquals(3, all.size)
        assertTrue(all.filter { it.kept }.any { RecordCodec.decode(library.load(it.id)!!.records[0])!![FieldId.Password] == "grow-more-9471" })
    }

    @Test fun `an old backup restores, and a task of the old domain becomes an unknown record`() = runBlocking {
        val record = NdefRecord(Tnf.EXTERNAL, "com.example.tagalong:task".encodeToByteArray(), TaskJson.encode(TaskDef("t", "Bedtime", listOf(Step.Wait(3)))).encodeToByteArray())
        val ndef = NdefCodec.encode(listOf(record)).toHex()
        // As the first version wrote it.
        val file = """{"format":"tagalong-backup","version":1,"groups":["Bedroom"],"tags":[{"name":"Nightstand","group":"Bedroom","content":{"uid":"536C93CD530001","chip":"Unknown","ndef":"$ndef","used":${record.encodedSize},"capacity":137,"access":"Open"}}]}"""
        assertEquals(ImportResult.Done(1, 0, 0, 0), backup.import(file.encodeToByteArray(), null))
        val t = library.tags.first().single()
        assertEquals("Nightstand", t.name); assertEquals(ChipModel.Unknown, t.chip); assertNull(t.mainType); assertNotNull(t.groupId); assertFalse(t.kept)
        val back = library.load(t.id)!!
        assertEquals(listOf(record), back.records); assertNull(RecordCodec.decode(back.records[0])); assertEquals(ChipModel.Unknown, back.chip)
    }

    @Test fun `a library of version 1 opens as version 2 with everything in it`() = runBlocking {
        val old = snapshot(drafts = arrayOf(wifi))
        val v1 = kotlinx.serialization.json.Json.parseToJsonElement(File("schemas/dev.xkaper.tagalong.core.data.TagalongDatabase/1.json").readText()).jsonObject["database"]!!.jsonObject
        val path = File(context.cacheDir, "v1-${System.nanoTime()}.db")
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(path, null).use { raw ->
            for (e in v1["entities"]!!.jsonArray.map { it.jsonObject }) {
                val table = e["tableName"]!!.jsonPrimitive.content
                fun run(sql: kotlinx.serialization.json.JsonElement) = raw.execSQL(sql.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                run(e["createSql"]!!); e["indices"]?.jsonArray?.forEach { run(it.jsonObject["createSql"]!!) }
            }
            v1["setupQueries"]!!.jsonArray.forEach { raw.execSQL(it.jsonPrimitive.content) }
            val sealed = vault.sealText(kotlinx.serialization.json.Json.encodeToString(StoredSnapshot.serializer(), old.store()))
            raw.execSQL("INSERT INTO tags (id, uid, name, chip, mainType, summary, words, groupId, savedAt, sealed) VALUES (7, ?, 'Sticker', 'Ntag215', 'Wifi', 'Fern Guest', '', NULL, 5, ?)", arrayOf(old.uid.toHex(), sealed))
            raw.version = 1
        }
        db.close()
        db = Room.databaseBuilder(context, TagalongDatabase::class.java, path.path).addMigrations(*TagalongDatabase.migrations).allowMainThreadQueries().build()
        library = Library(db.dao(), vault)
        val t = library.tagFor(old.uid)!!
        assertEquals(7L, t.id); assertEquals("Sticker", t.name); assertFalse(t.kept); assertEquals(old.records, library.load(7)!!.records)
        library.addKept(old, "Copy"); assertEquals(7L, library.save(old)); assertEquals(2, library.tags.first().size)
    }

    @Test fun `only an identical task counts as own`() = runBlocking {
        val t = TaskDef("x", "Bed", listOf(Step.Wait(3))); library.saveTask(t)
        assertTrue(library.isOwnTask(t)); assertFalse(library.isOwnTask(t.copy(steps = listOf(Step.Action("open_link", mapOf("url" to "https://e.example"))))))
    }
}
