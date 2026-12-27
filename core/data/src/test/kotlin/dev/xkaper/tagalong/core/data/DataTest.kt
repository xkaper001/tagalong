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
        db = Room.databaseBuilder(context, TagalongDatabase::class.java, file.path).allowMainThreadQueries().build()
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

    @Test fun `only an identical task counts as own`() = runBlocking {
        val t = TaskDef("x", "Bed", listOf(Step.Wait(3))); library.saveTask(t)
        assertTrue(library.isOwnTask(t)); assertFalse(library.isOwnTask(t.copy(steps = listOf(Step.Action("open_link", mapOf("url" to "https://e.example"))))))
    }
}
