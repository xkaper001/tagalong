package dev.xkaper.tagalong.app

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.xkaper.tagalong.core.chips.*
import dev.xkaper.tagalong.core.data.*
import dev.xkaper.tagalong.core.designsystem.*
import dev.xkaper.tagalong.core.ndef.*
import dev.xkaper.tagalong.core.nfc.*
import dev.xkaper.tagalong.core.system.*
import dev.xkaper.tagalong.core.tasks.*
import dev.xkaper.tagalong.feature.card.*
import dev.xkaper.tagalong.feature.library.*
import dev.xkaper.tagalong.feature.scan.*
import dev.xkaper.tagalong.feature.settings.*
import dev.xkaper.tagalong.feature.tag.*
import dev.xkaper.tagalong.feature.tasks.*
import dev.xkaper.tagalong.feature.tools.*
import dev.xkaper.tagalong.feature.write.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Calendar

/** Sample content from the pictures. It lives in tests only. */
object Sample {
    val dump = Dumps.import(File("../fixtures/studio-guest-ntag215.hex").readBytes())!!
    fun at(hour: Int, minute: Int, day: Int = 0) = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); add(Calendar.DAY_OF_YEAR, day) }.timeInMillis
    val records = dump.records()
    val snapshot = TagSnapshot(dump.uid!!, dump.chip, records, 157, 504, Access.Open, dump, taps = 47, signature = ByteArray(32), readAt = at(10, 42))
    val tag = CurrentTag(snapshot, "Studio guest sticker", 1)
    fun saved(id: Long, name: String, type: RecordType?, summary: String, chip: ChipModel = ChipModel.Ntag215, group: Long? = null) = SavedTag(id, "04:$id", name, chip, type, summary, "", group, at(10, 42))
    val tags = listOf(saved(1, "Studio guest sticker", RecordType.Wifi, "Fern Studio Guest"), saved(2, "Nightstand", RecordType.Task, "Bedtime", ChipModel.Ntag213), saved(3, "Front desk", RecordType.Contact, "Mara Fern", ChipModel.Ntag216), saved(4, "Box 1", RecordType.Link, "fernstudio.example/b/1", ChipModel.Ntag213, 1))
    val bedtime = TaskDef("1", "Bedtime", listOf(
        Step.Action("dnd", mapOf("on" to "1")), Step.Action("alarm", mapOf("time" to "405")), Step.If(Condition.TimeBetween(1320, 360), listOf(Step.Action("flashlight", mapOf("on" to "0"))), listOf(Step.Action("wifi", mapOf("on" to "0")))), Step.Wait(5),
    ), look = TaskLook.Moon)
    val tasks = listOf(bedtime, TaskDef("2", "Drive", listOf(Step.Action("bluetooth", mapOf("on" to "1")), Step.Action("navigate", mapOf("place" to "Work"))), look = TaskLook.Car), TaskDef("3", "Focus", listOf(Step.Action("dnd", mapOf("on" to "1"))), askFirst = true, look = TaskLook.Work))
    val drafts = records.mapNotNull(RecordCodec::decode)
    val cards = listOf(ShareCard(1, "Mara Fern", "Fern Studio", RecordType.Contact, records), ShareCard(2, "Portfolio", "fernstudio.example", RecordType.Link, records))
    val dumps = listOf(SavedDump(1, "Studio guest sticker", ChipModel.Ntag215, 540, at(10, 44)))
    val routes = SystemSwitch.entries.associateWith { ProviderKind.Panel } + (SystemSwitch.Wifi to ProviderKind.Shizuku)
    val history = listOf(HistoryItem(1, at(10, 42), HistoryAction.Read, "04:1", "Studio guest sticker", ChipModel.Ntag215, RecordType.Wifi, "Fern Studio Guest", true), HistoryItem(2, at(9, 5), HistoryAction.Write, "04:2", "Nightstand", ChipModel.Ntag213, RecordType.Task, "Bedtime", true), HistoryItem(3, at(18, 40, -1), HistoryAction.Erase, "04:3", "", ChipModel.Ntag213, null, "", false))
    val batch = Batch("boxes.csv", listOf("page", "label"), (1..24).map { listOf("fernstudio.example/b/$it", "Box $it") }, listOf(ColumnMapping(0, RecordType.Link, FieldId.Url), ColumnMapping(1, RecordType.Text, FieldId.Text)), done = setOf(0, 1))
    val table = JapanTransit.Card(2450, listOf(JapanTransit.Entry(JapanTransit.Kind.Ride, 2026, 3, 9, 2450, -210), JapanTransit.Entry(JapanTransit.Kind.Bus, 2026, 3, 8, 2660, -230), JapanTransit.Entry(JapanTransit.Kind.TopUp, 2026, 3, 7, 2890, 2000), JapanTransit.Entry(JapanTransit.Kind.Purchase, 2026, 3, 6, 890, null)))
    private fun talk(hex: String) = hex.hexToBytesOrNull()!!
    val console = ConsoleUi(listOf("60" to "00 04 04 02 01 00 11 03", "30 04" to "03 9A 91 01 19 55 04 66 65 72 6E 73 74 75 64 69").flatMap { (q, a) -> listOf(ConsoleLine(true, q, NtagCommands.describe(talk(q))), ConsoleLine(false, a, NtagCommands.describe(talk(q)), talk(a))) }, ChipModel.Ntag215, true, listOf("60"))
    val inspect = InspectUi(tag)

    class Shot(val height: Int, val tab: MainTab? = null, val content: @Composable () -> Unit)

    /** Named like the pictures where there is one. */
    val shots: Map<String, Shot> = linkedMapOf(
        "Main" to Shot(844, MainTab.Scan) { ScanScreen(ScanUi(last = LastScan(1, "Studio guest sticker", RecordType.Wifi, at(10, 42)))) },
        "NfcOff" to Shot(844, MainTab.Scan) { ScanScreen(ScanUi(nfc = NfcStatus.Off)) },
        "NoNfc" to Shot(844, MainTab.Scan) { ScanScreen(ScanUi(nfc = NfcStatus.Missing)) },
        "Hold" to Shot(844) { TouchScreen(TouchUi.Waiting(JobKind.Write, 3, SpotHint.Camera, NfcStatus.On)) },
        "Reading" to Shot(844) { TouchScreen(TouchUi.Working(JobKind.Read, TagProgress.ReadingRecord(ChipModel.Ntag215, 2, 3, 0.6f), ChipModel.Ntag215)) },
        "Lost" to Shot(844) { TouchScreen(TouchUi.Lost(JobKind.Read, false, 2, 3, SpotHint.Camera)) },
        "LostWrite" to Shot(844) { TouchScreen(TouchUi.Lost(JobKind.Write, true, 0, 0, SpotHint.Unknown)) },
        "WrongPassword" to Shot(844) { TouchScreen(TouchUi.Trouble(JobKind.Read, Problem.WrongPassword, false, 0)) },
        "TooLarge" to Shot(844) { TouchScreen(TouchUi.Trouble(JobKind.Write, Problem.TooLarge, false, 32)) },
        "Locked" to Shot(844) { TouchScreen(TouchUi.Trouble(JobKind.Write, Problem.Locked, false, 0)) },
        "Written" to Shot(844) { TouchScreen(TouchUi.Success(JobKind.Write, 3, 157, true, true)) },
        "Tag" to Shot(1100) { TagScreen(TagUi(tag)) },
        "Memory" to Shot(844) { MemoryScreen(MemoryUi(dump, MemoryMap.regions(dump))) },
        "EditBytes" to Shot(844) { EditBytesScreen(MemoryUi(dump, MemoryMap.regions(dump), edits = mapOf(6 to "01020304"))) },
        "Write" to Shot(1660, MainTab.Write) { WriteScreen(WriteUi()) },
        "Compose" to Shot(1000) { ComposeScreen(composeUi(Build(drafts, 1), tasks)) },
        "ComposeEmpty" to Shot(844) { ComposeScreen(composeUi(Build(), tasks)) },
        "Tasks" to Shot(1560, MainTab.Tasks) { TasksScreen(TasksUi(tasks, routes)) },
        "TasksLive" to Shot(1700, MainTab.Tasks) { TasksScreen(TasksUi(tasks, routes, offerLive = true)) },
        "TaskBuilder" to Shot(1100) { TaskBuilderScreen(builderUi(bedtime, tags, routes)) },
        "RunTask" to Shot(844) { RunTaskScreen(RunUi(bedtime, true, false, routes = routes)) },
        "RunDone" to Shot(844) { RunTaskScreen(RunUi(bedtime, true, true, finished = true, log = listOf(Step.Action("dnd") to StepOutcome.Done, Step.Action("wifi") to StepOutcome.OpenedPage, Step.Action("brightness") to StepOutcome.NeedsPermission(Need.ModifySettings)), routes = routes)) },
        "Tools" to Shot(2320, MainTab.Tools) { ToolsScreen() },
        "Licenses" to Shot(844) { LicensesScreen() },
        "History" to Shot(844, MainTab.Library) { LibraryScreen(LibraryUi(tags, history = history), startTab = 2) },
        "LibraryAdd" to Shot(890, MainTab.Library) { LibraryScreen(LibraryUi(tags), startAdding = true) },
        "Library" to Shot(890, MainTab.Library) { LibraryScreen(LibraryUi(tags, listOf(TagGroup(1, "Moving boxes", 12)), cards)) },
        "LibraryEmpty" to Shot(844, MainTab.Library) { LibraryScreen(LibraryUi()) },
        "LibraryNoHits" to Shot(844, MainTab.Library) { LibraryScreen(LibraryUi(tags, query = "zzz")) },
        "Emulate" to Shot(844) { CardScreen(CardUi(cards, sharing = true, reads = 3)) },
        "EditCard" to Shot(1100) { EditCardScreen(EditCardUi(loaded = true)) },
        "Settings" to Shot(1290) { SettingsScreen(AppSettings(), live = false, analyticsId = "019e4555-460e-7000-8b74-079c7e43830d") },
        "Advanced" to Shot(1300) { AdvancedScreen(AdvancedUi(mapOf(ProviderKind.Standard to ProviderStatus.Ready, ProviderKind.Shizuku to ProviderStatus.NeedsAccess, ProviderKind.Root to ProviderStatus.TurnedOff), routes)) },
        "Backup" to Shot(844) { BackupScreen(BackupUi(at(9, 0, -1))) },
        "Copy" to Shot(844) { CopyScreen(CopyUi(tag, done = 4, total = 10)) },
        "WriteMany" to Shot(880) { WriteManyScreen(BatchUi(batch)) },
        "WriteManyStart" to Shot(844) { WriteManyScreen(BatchUi(build = Build(drafts))) },
        "Erase" to Shot(900) { EraseScreen(EraseUi(tag)) },
        "Compare" to Shot(868) { CompareScreen(CompareUi(tag, CurrentTag(snapshot.copy(records = records.dropLast(1) + RecordCodec.encode(Draft.of(RecordType.Text, FieldId.Text to "Back at noon")), taps = 12), "Desk sticker"))) },
        "ComparePick" to Shot(844) { CompareScreen(CompareUi(tag)) },
        "QR" to Shot(860) { QrScreen(QrUi("Studio guest sticker", listOf(QrSource(RecordType.Link, "fernstudio.example/guest", "https://fernstudio.example/guest", false), QrSource(RecordType.Text, "Ask at the desk", "Ask at the desk", false)))) },
        "QrToTag" to Shot(844) { QrScreen(QrUi(), true) },
        "NoCamera" to Shot(844) { QrCameraScreen(CameraAccess.Denied) },
        "ChipCheck" to Shot(930) { ChipCheckScreen(InspectUi(CurrentTag(snapshot.copy(uid = GENUINE_UID.hexToBytesOrNull()!!, signature = GENUINE_SIGNATURE.hexToBytesOrNull()), "Sticker"))) },
        "ChipCheckNoMatch" to Shot(930) { ChipCheckScreen(inspect) },
        "TapCounter" to Shot(844) { TapCounterScreen(inspect) },
        "ChipCheckOther" to Shot(844) { ChipCheckScreen(InspectUi(CurrentTag(snapshot.copy(chip = ChipModel.Ntag213Compatible, signature = null), "Sticker"))) },
        "CopyFailed" to Shot(844) { TouchScreen(TouchUi.Trouble(JobKind.Erase, Problem.CopyFailed, false, 0)) },
        "TapCounterOff" to Shot(844) { TapCounterScreen(InspectUi(tag.copy(snapshot = snapshot.copy(taps = null)))) },
        "SaveDump" to Shot(844) { SaveDumpScreen(SaveDumpUi(tag)) },
        "Restore" to Shot(880) { RestoreScreen(RestoreUi(dumps, dumps[0], dump, snapshot)) },
        "Transit" to Shot(880) { TransitScreen(TransitUi(ChipModel.Unknown, table)) },
        "TransitPrivate" to Shot(844) { TransitScreen(TransitUi(ChipModel.Desfire)) },
        "Antenna" to Shot(844) { AntennaScreen(AntennaUi(TouchLevel.Steady)) },
        "Protect" to Shot(1000) { ProtectScreen(ProtectUi(tag, password = "fern")) },
        "ProtectRemove" to Shot(844) { ProtectScreen(ProtectUi(tag), 2) },
        "Keys" to Shot(844) { KeysScreen(KeysUi(listOf(SectorKey(1, "Office door", false, (0..5).toSet()), SectorKey(2, "Locker", true, setOf(8, 9))), open = (0..5).toSet() + setOf(8, 9))) },
        "Console" to Shot(844) { ConsoleScreen(console, start = "3A 04 0F") },
        "LinkMirror" to Shot(900) { LinkMirrorScreen(MirrorUi("https://fernstudio.example/t", uid = snapshot.uid, taps = 47, fromTag = true)) },
        "Webhook" to Shot(1000) { WebhookScreen(WebhookUi(true, "https://hooks.fernstudio.example/tap", request = WebRequest.forScan("https://hooks.fernstudio.example/tap", "POST", snapshot), fromTag = true, result = WebResult(200, 142))) },
    )
}

/** Draws every screen in light, dark and with 200% text, to compare with design/ by eye. Also checks labels and touch sizes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w390dp-h2400dp-xhdpi", application = android.app.Application::class)
abstract class Screens {
    @get:Rule val rule = createComposeRule()


    protected fun draw(folder: String, dark: Boolean, font: Float) {
        var now by mutableStateOf(Sample.shots.entries.first())
        val dir = File(System.getProperty("shots"), folder).apply { mkdirs() }
        android.os.SystemClock.setCurrentTimeMillis(System.currentTimeMillis())
        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true, LocalDensity provides Density(LocalDensity.current.density, font)) {
                TagalongTheme(dark = dark) { key(now.key) {
                    val s = now.value
                    Box(Modifier.width(390.dp).height(if (font > 1f) 1688.dp else s.height.dp).testTag("shot")) {
                        CompositionLocalProvider(LocalBarSpace provides if (s.tab != null) BarHeight else 0.dp) { s.content() }
                        if (s.tab != null) ShapeShifterBar(s.tab, {}, Modifier.align(Alignment.BottomCenter))
                    }
                } }
            }
        }
        val problems = ArrayList<String>()
        for (e in Sample.shots) {
            rule.runOnIdle { now = e }
            rule.waitForIdle()
            File(dir, "${e.key}.png").outputStream().use { rule.onNodeWithTag("shot").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
            rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().forEach { n ->
                val c = n.config
                val name = (c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + listOfNotNull(c.getOrNull(SemanticsProperties.EditableText)?.text)).joinToString(" ")
                if (name.isBlank() && SemanticsActions.SetText !in c) problems += "${e.key}: button without a name at ${n.boundsInRoot}"
                val w = n.touchBoundsInRoot.width / 2; val h = n.touchBoundsInRoot.height / 2
                // Half scrolled out of view says nothing about its size.
                val whole = n.boundsInRoot.width.toInt() + 1 >= n.size.width && n.boundsInRoot.height.toInt() + 1 >= n.size.height
                if (whole && w < 47.5f || whole && h < 47.5f) problems += "${e.key}: \"$name\" is only ${w.toInt()} x ${h.toInt()} dp"
            }
        }
        assertEquals("", problems.distinct().joinToString("\n"))
    }
}

// One class each, so they run side by side.
class LightScreensTest : Screens() { @Test fun light() = draw("light", false, 1f) }
class DarkScreensTest : Screens() { @Test fun dark() = draw("dark", true, 1f) }
class LargeTextScreensTest : Screens() { @Test fun large() = draw("large", false, 2f) }

class WideScreensTest : Screens() {
    /** The unfolded layout: the bar stands up and the tag sits beside its list. */
    @Test @Config(qualifiers = "w1040dp-h812dp-xhdpi") fun wide() {
        val dir = File(System.getProperty("shots"), "wide").apply { mkdirs() }
        var dark by mutableStateOf(false)
        android.os.SystemClock.setCurrentTimeMillis(System.currentTimeMillis())
        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) { TagalongTheme(dark = dark) {
                val nav = remember { AppNavigator(androidx.navigation3.runtime.NavBackStack(Route.Scan, Route.Library, Route.Tag(1))) }
                Shell(nav) { r -> if (r is Route.Tag) TagScreen(TagUi(Sample.tag)) else LibraryScreen(LibraryUi(Sample.tags, listOf(TagGroup(1, "Moving boxes", 12)), Sample.cards)) }
            } }
        }
        for (d in listOf(false, true)) {
            rule.runOnIdle { dark = d }
            rule.waitForIdle()
            File(dir, if (d) "FoldableDark.png" else "Foldable.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        rule.onNodeWithText("Kept tags").assertIsDisplayed()
        rule.onNodeWithText("Protect").assertIsDisplayed()
    }
}

/** The phone of the first test: 1272 x 2800 pixels at 560 dpi. Its status bar and gesture bar take room as well. */
@Config(qualifiers = "w363dp-h800dp-560dpi") class PhoneScreensTest : Screens() {
    @Test fun `turn on NFC is in full view without scrolling`() {
        rule.setContent { CompositionLocalProvider(LocalReduceMotion provides true) { TagalongTheme {
            Box(Modifier.fillMaxSize().padding(top = 40.dp, bottom = 24.dp).testTag("page")) {
                CompositionLocalProvider(LocalBarSpace provides BarHeight) { ScanScreen(ScanUi(nfc = NfcStatus.Off, last = LastScan(1, "Studio guest sticker", RecordType.Wifi, Sample.at(10, 42)))) }
                ShapeShifterBar(MainTab.Scan, {}, Modifier.align(Alignment.BottomCenter))
            }
        } } }
        val button = rule.onNodeWithText("Turn on NFC").assertIsDisplayed().getUnclippedBoundsInRoot()
        val page = rule.onNodeWithTag("page").getUnclippedBoundsInRoot()
        assertTrue("${button.bottom} against ${page.bottom - BarHeight}", button.bottom <= page.bottom - BarHeight)
    }

    @Test fun `new answers scroll into view`() {
        fun lines(n: Int) = (1..n).flatMap { listOf(ConsoleLine(true, "30 %02X".format(it)), ConsoleLine(false, "answer $it")) }
        var ui by mutableStateOf(ConsoleUi(lines(1), ChipModel.Ntag213, true)); var room by mutableStateOf(800.dp)
        rule.setContent { TagalongTheme { Box(Modifier.fillMaxWidth().height(room)) { ConsoleScreen(ui) } } }
        for (n in 2..12) { rule.runOnIdle { ui = ui.copy(lines = lines(n)) }; rule.waitForIdle(); rule.onNodeWithText("answer $n").assertIsDisplayed() }
        // The keyboard opens.
        rule.runOnIdle { room = 480.dp }; rule.waitForIdle()
        rule.onNodeWithText("answer 12").assertIsDisplayed()
        rule.onNodeWithText("answer 1").assertIsNotDisplayed()
    }
}

/** A real chip's public example, the same one the chip tests use. */
private const val GENUINE_UID = "04E10CDA993C80"
private const val GENUINE_SIGNATURE = "8B76052EE42F5567BEB53238B3E3F9950707C0DCC956B5C5EFCFDB709B2D82B3"
