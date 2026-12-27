package dev.xkaper.tagalong.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.xkaper.tagalong.core.chips.ChipModel
import dev.xkaper.tagalong.core.data.*
import dev.xkaper.tagalong.core.ndef.*
import dev.xkaper.tagalong.core.nfc.*
import dev.xkaper.tagalong.core.tasks.*
import org.junit.Assert.assertEquals
import org.junit.Assert.*
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.InputStream
import java.io.OutputStream
import java.security.*
import java.security.cert.Certificate
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import javax.crypto.KeyGenerator
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey

/** The computer has no Android Keystore. This stand-in keeps the key in memory, for tests only. */
class MemoryKeystore : KeyStoreSpi() {
    override fun engineGetKey(alias: String, password: CharArray?): Key? = keys[alias]
    override fun engineContainsAlias(alias: String) = alias in keys
    override fun engineLoad(stream: InputStream?, password: CharArray?) = Unit
    override fun engineAliases(): Enumeration<String> = Collections.enumeration(keys.keys)
    override fun engineSize() = keys.size
    override fun engineIsKeyEntry(alias: String) = alias in keys
    override fun engineIsCertificateEntry(alias: String) = false
    override fun engineGetCertificateChain(alias: String?): Array<Certificate>? = null
    override fun engineGetCertificate(alias: String?): Certificate? = null
    override fun engineGetCreationDate(alias: String?): Date? = null
    override fun engineGetCertificateAlias(cert: Certificate?): String? = null
    override fun engineSetKeyEntry(alias: String, key: Key, password: CharArray?, chain: Array<out Certificate>?) = Unit
    override fun engineSetKeyEntry(alias: String, key: ByteArray, chain: Array<out Certificate>?) = Unit
    override fun engineSetCertificateEntry(alias: String, cert: Certificate?) = Unit
    override fun engineDeleteEntry(alias: String) { keys.remove(alias) }
    override fun engineStore(stream: OutputStream?, password: CharArray?) = Unit
    companion object { val keys = HashMap<String, SecretKey>() }
}

class MemoryKeyGenerator : KeyGeneratorSpi() {
    private var alias = ""
    override fun engineInit(random: SecureRandom?) = Unit
    override fun engineInit(size: Int, random: SecureRandom?) = Unit
    override fun engineInit(spec: java.security.spec.AlgorithmParameterSpec, random: SecureRandom?) { alias = (spec as android.security.keystore.KeyGenParameterSpec).keystoreAlias }
    override fun engineGenerateKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { MemoryKeystore.keys[alias] = it }
}

/** Runs the whole app with simulated tags: real navigation, database and settings. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp-xhdpi")
class AppFlowTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    companion object {
        @JvmStatic @BeforeClass fun keystore() {
            // Every simulated Android version has classes of its own, so the stand-in of another one does not fit.
            Security.removeProvider("AndroidKeyStore")
            Security.addProvider(object : @Suppress("DEPRECATION") Provider("AndroidKeyStore", 1.0, "test") { init { put("KeyStore.AndroidKeyStore", MemoryKeystore::class.java.name); put("KeyGenerator.AES", MemoryKeyGenerator::class.java.name) } })
        }
        fun tag(vararg drafts: Draft, chip: ChipModel = ChipModel.Ntag215, n: Int = 1): FakeTag = FakeTag(chip, byteArrayOf(4, 1, 2, 3, 4, 5, n.toByte())).also { t ->
            if (drafts.isEmpty()) return@also
            val m = NdefCodec.encode(drafts.map(RecordCodec::encode))
            (byteArrayOf(3, m.size.toByte()) + m + 0xFE.toByte()).copyInto(t.memory, 16)
        }
        fun content(t: FakeTag): List<NdefRecord> = NdefCodec.parse(t.memory.copyOfRange(18, 18 + t.memory[17].toUByte().toInt()))
    }

    private fun touch(t: FakeTag, loseAfter: Int = Int.MAX_VALUE, look: FakeLook = FakeLook.Named) = rule.runOnUiThread { rule.activity.bench.onTag(FakeTagSession(t, loseAfter, look = look)) }
    private fun see(text: String) = try { rule.waitUntilAtLeastOneExists(hasText(text, substring = true) or hasContentDescription(text, substring = true), 10_000) } catch (e: ComposeTimeoutException) {
        val seen = rule.onAllNodes(isRoot()).fetchSemanticsNodes().flatMap { r -> ArrayList<String>().also { l -> fun walk(n: androidx.compose.ui.semantics.SemanticsNode) { l += n.config.filter { it.key.name in setOf("Text", "ContentDescription") }.map { it.value.toString() }; n.children.forEach(::walk) }; walk(r) } }
        throw AssertionError("\"$text\" is missing. On screen: $seen", e)
    }
    private fun press(text: String) { see(text); rule.onAllNodes((hasText(text) or hasContentDescription(text)) and hasClickAction()).onFirst().let { runCatching { it.performScrollTo() }; it.performClick() } }
    private fun buzz() = org.robolectric.Shadows.shadowOf(rule.activity.getSystemService(android.os.VibratorManager::class.java).defaultVibrator)
    private val link = Draft.of(RecordType.Link, FieldId.Url to "https://example.com/hello")

    @Test fun `a tag opens its page, and back returns to Scan`() {
        see("Scan"); touch(tag(link)); see("example.com/hello")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        see("My card"); see("Last scan")
    }

    @Test fun `an interrupted read says nothing changed and tries again`() {
        see("Scan"); val t = tag(link); touch(t, loseAfter = 2); see("Nothing on it changed")
        assertEquals("two short pulses", listOf(0L, 70L, 110L, 70L), buzz().pattern?.toList())
        touch(t); see("example.com/hello")
        rule.waitUntil(5_000) { buzz().milliseconds == 320L }
    }

    @Test fun `every tab opens`() {
        for ((tab, text) in listOf("Write" to "What goes on it", "Tasks" to "New task", "Tools" to "Toolbox", "Library" to "Library", "Scan" to "My card")) { press(tab); see(text) }
    }

    @Test fun `erase keeps a copy and empties the tag`() {
        val t = tag(link)
        press("Tools"); see("Toolbox"); press("Erase"); see("it clean"); press("Erase tag")
        see("Erase this tag?"); rule.onAllNodes(hasText("Erase tag") and hasClickAction()).onLast().performClick()
        rule.waitUntil(10_000) { rule.activity.bench.state.value is BenchState.Waiting }
        touch(t)
        rule.waitUntil(10_000) { rule.activity.bench.state.value is BenchState.Done }
        assertTrue(content(t).isEmpty())
        press("Done"); see("it clean")
    }

    @Test fun `the copy kept before an erase shows the old content, also for a saved tag`() {
        val t = tag(Draft.of(RecordType.Text, FieldId.Text to "Hello tag two"), chip = ChipModel.Ntag213, n = 9)
        val library = rule.activity.desk.let { d -> ScanDesk::class.java.getDeclaredField("library").apply { isAccessible = true }.get(d) as Library }
        kotlinx.coroutines.runBlocking { library.save(TagOperations(FakeTagSession(t, look = FakeLook.Unnamed)).read(), "Mine") }
        press("Tools"); press("Erase"); press("Erase tag"); see("Erase this tag?"); rule.onAllNodes(hasText("Erase tag") and hasClickAction()).onLast().performClick()
        rule.waitUntil(10_000) { rule.activity.bench.state.value is BenchState.Waiting }
        touch(t, look = FakeLook.Unnamed); rule.waitUntil(10_000) { rule.activity.bench.state.value is BenchState.Done }
        assertTrue(content(t).isEmpty())
        press("Done"); press("Back"); press("Library"); press("a tag, before erasing"); see("Hello tag two")
    }

    @Test fun `write many counts a tag that Android reads back wrong`() {
        rule.runOnUiThread { rule.activity.desk.edit { it.copy(drafts = listOf(link)) } }
        press("Tools"); press("Write many"); press("Start"); see("0 written"); press("Write tag 1")
        rule.waitUntil(10_000) { rule.activity.bench.state.value is BenchState.Waiting }
        touch(tag(chip = ChipModel.Ntag213, n = 7), look = FakeLook.Unnamed); see("1 written"); press("Write tag 2")
        rule.waitUntil(10_000) { rule.activity.bench.state.value is BenchState.Waiting }
        touch(tag(chip = ChipModel.Ntag213, n = 8), look = FakeLook.OtherType); see("2 written")
    }

    @Test fun `a task that was just written does not run while its tag is still there`() {
        val json = TaskJson.encode(TaskDef("mine", "Bedtime", listOf(Step.Action("volume_media", mapOf("level" to "10")))))
        val t = tag(n = 6)
        rule.runOnUiThread { rule.activity.desk.edit { Build(listOf(Draft.of(RecordType.Task, FieldId.TaskJson to json))) } }
        rule.runOnUiThread { rule.activity.bench.start(TagJob(JobKind.Write, writes = true) { ops, _ -> ops.write(listOf(RecordCodec.encode(Draft.of(RecordType.Task, FieldId.TaskJson to json)))) }) }
        touch(t); rule.waitUntil(10_000) { rule.activity.bench.state.value is BenchState.Done }
        val done = rule.activity.bench.state.value
        repeat(3) { touch(t); rule.waitForIdle(); assertSame(done, rule.activity.bench.state.value) }
        rule.onNodeWithText("Bedtime").assertDoesNotExist()
    }

    @Test fun `copy counts each tag once and keeps the serial number`() {
        see("Scan"); touch(tag(link)); see("example.com/hello")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        press("Tools"); press("Copy"); see("Copying")
        val target = tag(n = 2); val uid = target.uid.copyOf()
        press("Copy tag 1"); rule.waitUntil(10_000) { rule.activity.bench.state.value is BenchState.Waiting }
        touch(target); see("All copied")
        assertArrayEquals(uid, target.uid)
        assertEquals("https://example.com/hello", UriRecord.decode(content(target).single()))
    }

    @Test fun `touching the same tag again runs its toggle again`() {
        val n = rule.activity.application.getSystemService(android.app.NotificationManager::class.java)
        org.robolectric.Shadows.shadowOf(n).setNotificationPolicyAccessGranted(true); n.setInterruptionFilter(android.app.NotificationManager.INTERRUPTION_FILTER_ALL)
        val task = TaskDef("mine", "Quiet", listOf(Step.Action("dnd", mapOf("on" to ActionRegistry.TOGGLE))))
        val library = rule.activity.desk.let { d -> ScanDesk::class.java.getDeclaredField("library").apply { isAccessible = true }.get(d) as Library }
        kotlinx.coroutines.runBlocking { library.saveTask(task) }
        val t = tag(Draft.of(RecordType.Task, FieldId.TaskJson to TaskJson.encode(task)))
        see("Scan")
        for (filter in listOf(android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY, android.app.NotificationManager.INTERRUPTION_FILTER_ALL, android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY)) {
            // As if the tag had been away for a while. Otherwise it counts as the same touch.
            TagWorkbench::class.java.getDeclaredField("rested").apply { isAccessible = true }.set(rule.activity.bench, null)
            touch(t); rule.waitUntil(10_000) { rule.waitForIdle(); n.currentInterruptionFilter == filter }; see("Run again")
        }
        // However often it ran, one step back is the tag and the next is Scan.
        repeat(2) { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
        see("My card")
    }

    @Test fun `a task from a stranger's tag shows its steps and does not run`() {
        val json = TaskJson.encode(TaskDef("someone-else", "Surprise", listOf(Step.Action("volume_media", mapOf("level" to "100")))))
        see("Scan"); touch(tag(Draft.of(RecordType.Task, FieldId.TaskJson to json)))
        see("Surprise"); see("Run now")
        rule.onNodeWithText("Done").assertDoesNotExist()
    }
}

/** The same app on a phone that has NFC. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 36], qualifiers = "w390dp-h844dp-xhdpi")
class NfcSwitchTest {
    @get:Rule(order = 0) val hardware = object : org.junit.rules.ExternalResource() {
        override fun before() {
            val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
            org.robolectric.Shadows.shadowOf(app.packageManager).setSystemFeature(android.content.pm.PackageManager.FEATURE_NFC, true)
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    companion object { @JvmStatic @BeforeClass fun keystore() = AppFlowTest.keystore() }

    @Test fun `switching NFC with the app open shows at once and reading starts again`() {
        rule.waitForIdle()
        // The very adapter the app holds: the simulated phone hands out more than one.
        val adapter = NfcController::class.java.getDeclaredField("adapter").apply { isAccessible = true }.get(rule.activity.nfc) as android.nfc.NfcAdapter
        val shadow = org.robolectric.Shadows.shadowOf(adapter)
        fun switch(on: Boolean) = rule.runOnUiThread {
            shadow.setEnabled(on); if (!on) adapter.disableReaderMode(rule.activity)
            rule.activity.sendBroadcast(android.content.Intent(android.nfc.NfcAdapter.ACTION_ADAPTER_STATE_CHANGED)); org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }
        fun button(shown: Boolean) = rule.waitUntil(10_000) { rule.onAllNodesWithText("Turn on NFC").fetchSemanticsNodes().isNotEmpty() == shown }
        for (i in 1..2) {
            switch(true); assertEquals(NfcStatus.On, rule.activity.nfc.status.value); button(false); assertTrue(shadow.isInReaderMode)
            switch(false); assertEquals(NfcStatus.Off, rule.activity.nfc.status.value); button(true); assertFalse(shadow.isInReaderMode)
        }
    }
}
