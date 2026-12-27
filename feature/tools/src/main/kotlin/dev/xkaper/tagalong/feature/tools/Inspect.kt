package dev.xkaper.tagalong.feature.tools

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.xkaper.tagalong.core.chips.*
import dev.xkaper.tagalong.core.data.*
import dev.xkaper.tagalong.core.data.Library
import dev.xkaper.tagalong.core.designsystem.*
import dev.xkaper.tagalong.core.designsystem.Card
import dev.xkaper.tagalong.core.designsystem.R as D
import dev.xkaper.tagalong.core.ndef.*
import dev.xkaper.tagalong.core.nfc.*
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The tools that look at one tag start from the tag at hand and can read another. */
data class InspectUi(val tag: CurrentTag? = null)

@HiltViewModel
class InspectViewModel @Inject constructor(bench: TagWorkbench, private val desk: ScanDesk, private val library: Library) : JobViewModel(bench) {
    val ui: StateFlow<InspectUi> = desk.current.map(::InspectUi).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), InspectUi(desk.current.value))
    fun read() = begin(TagJob(JobKind.Inspect) { ops, session ->
        val s = ops.read(desk.passwordFor(session.identity.uid))
        val known = library.tagFor(s.uid)
        desk.show(s, known?.name ?: mainRecord(s.records)?.second?.take(60).orEmpty(), known?.id)
    })
    fun switchCounterOn() = begin(TagJob(JobKind.Counter, writes = true) { ops, session ->
        val uid = session.identity.uid; val password = desk.passwordFor(uid)
        ops.enableCounter(password); desk.note(HistoryAction.Edit, ops, uid, password)
    })
}

@Composable
fun ChipCheckRoute(vm: InspectViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    val context = LocalContext.current
    ChipCheckScreen(ui, { nav.back() }, { vm.read(); nav.open(Route.Touch) }) { shareText(context, it) }
}

@Composable
fun ChipCheckScreen(ui: InspectUi, onBack: () -> Unit = {}, onRead: () -> Unit = {}, onShare: (String) -> Unit = {}) {
    val s = ui.tag?.snapshot
    val result = remember(s) { s?.let { if (it.signature == null || !it.chip.hasSignature) OriginalityCheck.Result.NotSupported else OriginalityCheck.verify(it.chip, it.uid, it.signature!!) } }
    val x = Tagalong.extra
    val good = result == OriginalityCheck.Result.Genuine; val bad = result == OriginalityCheck.Result.NoMatch
    val page = when { good -> Tone(x.barMint, x.codeBackground); bad -> Tones.dangerSoft; else -> Tones.yellow }
    val soft = Tone(lerp(page.container, Color.White, if (bad) 0f else 0.4f), page.content).let { if (bad) Tone(lerp(page.container, Tagalong.colors.error, 0.12f), page.content) else it }
    val title = stringResource(when { s == null -> R.string.real_chip; good -> R.string.genuine; bad -> R.string.no_match; else -> R.string.no_signature })
    Screen(
        background = page.container, contentColor = page.content, spacing = 10.dp,
        top = { TopRow(onBack, tone = soft) { if (s != null) { val text = title.replace('\n', ' ') + ": " + s.chip.label + ", " + s.uidText; RoundButton(D.drawable.ic_share, stringResource(D.string.share), { onShare(text) }, tone = soft) } } },
        bottom = { BigButton(stringResource(if (s == null) D.string.scan_a_tag else R.string.check_another), onRead, Modifier.fillMaxWidth(), D.drawable.ic_contactless, if (bad) Tones.danger else if (good) Tones.green else Tones.onYellow) },
    ) {
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), Alignment.Center) {
            val big = when { good -> Tone(x.bar, x.barMint); bad -> Tones.danger; else -> Tones.onYellow }
            FormBox(if (bad) Form.Moment else Form.Waiting, big.container, Modifier.size(270.dp)) { Symbol(if (bad) D.drawable.ic_warning else if (good) D.drawable.ic_verified else D.drawable.ic_search, Modifier.size(134.dp), tint = big.content) }
        }
        Headline(title, size = 50.sp, color = page.content)
        AnnouncedText(stringResource(when { s == null -> R.string.real_chip_text; good -> R.string.genuine_text; bad -> R.string.no_match_text; else -> R.string.no_signature_text }))
        if (s != null) {
            val row = Tone(lerp(page.container, if (bad) Tagalong.extra.row else Color.White, if (bad) 0.5f else 0.68f), page.content)
            Column(Modifier.padding(top = 6.dp), Arrangement.spacedBy(3.dp)) {
                ItemRow(stringResource(R.string.chip), segmentShape(0, 3), subtitle = s.chip.label, tone = row, leading = { RowIcon(D.drawable.ic_memory) })
                ItemRow(stringResource(R.string.tools_serial), segmentShape(1, 3), subtitle = s.uidText, tone = row, leading = { RowIcon(D.drawable.ic_fingerprint) })
                ItemRow(stringResource(R.string.signature), segmentShape(2, 3), subtitle = stringResource(if (s.signature != null) R.string.signature_text else R.string.signature_none), tone = row, leading = { RowIcon(D.drawable.ic_key) })
            }
            if (good || bad) Text(stringResource(R.string.maker_only), Modifier.padding(4.dp), style = Type.label)
        }
    }
}

@Composable
fun TapCounterRoute(vm: InspectViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    TapCounterScreen(ui, { nav.back() }, { vm.read(); nav.open(Route.Touch) }) { vm.switchCounterOn(); nav.open(Route.Touch) }
}

@Composable
fun TapCounterScreen(ui: InspectUi, onBack: () -> Unit = {}, onRead: () -> Unit = {}, onSwitchOn: () -> Unit = {}) {
    val s = ui.tag?.snapshot
    ToolScreen(stringResource(R.string.tap_counter), onBack, headlineSize = 48.sp, spacing = 10.dp, subtitle = if (s != null) tagName(ui.tag) else null,
        bottom = { BigButton(stringResource(if (s == null) D.string.scan_a_tag else R.string.read_again), onRead, Modifier.fillMaxWidth(), D.drawable.ic_contactless) }) {
        when {
            s == null -> EmptyState(D.drawable.ic_speed, stringResource(R.string.how_often), stringResource(R.string.how_often_text), form = Form.Inspect)
            s.taps != null -> Card(Modifier.fillMaxWidth(), Tones.yellow, RoundedCornerShape(48.dp)) { Box(Modifier.fillMaxWidth().heightIn(min = 240.dp)) {
                FormBox(Form.Inspect, Tagalong.extra.secondaryStrong, Modifier.align(Alignment.TopEnd).offset(34.dp, (-34).dp).size(180.dp)) { Symbol(D.drawable.ic_speed, Modifier.offset((-6).dp, 8.dp).size(76.dp)) }
                Column(Modifier.align(Alignment.BottomStart).padding(24.dp)) { FitText("%,d".format(s.taps), Type.headline(84.sp)); Text(pluralStringResource(R.plurals.taps_so_far, s.taps!!), style = Type.button) }
            } }
            s.chip.hasTapCounter -> Note(stringResource(R.string.counter_off_text), title = stringResource(R.string.counter_off), tone = Tones.yellow) { PillButton(stringResource(R.string.switch_on), onSwitchOn, Modifier.padding(top = 10.dp), tone = Tones.onYellow) }
            else -> Note(stringResource(R.string.no_counter_text), title = stringResource(R.string.no_counter), tone = Tones.yellow)
        }
        Text(stringResource(R.string.counter_text), Modifier.padding(6.dp), style = Type.body, color = Tagalong.colors.onSurfaceVariant)
    }
}

// Save a dump

data class SaveDumpUi(val tag: CurrentTag? = null, val format: DumpFormat = DumpFormat.Bin, val includeSecrets: Boolean = false, val message: Int? = null) {
    val dump get() = tag?.snapshot?.dump
    val hasSecrets get() = dump?.let { it.chip.family == ChipFamily.Classic || Redact.hasSecrets(it.records()) } == true
}

@HiltViewModel
class SaveDumpViewModel @Inject constructor(bench: TagWorkbench, private val desk: ScanDesk, private val library: Library, private val secrets: Secrets, @ApplicationContext private val context: Context) : JobViewModel(bench) {
    private val state = MutableStateFlow(SaveDumpUi())
    val ui: StateFlow<SaveDumpUi> = combine(state, desk.current) { s, t -> s.copy(tag = t) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SaveDumpUi(desk.current.value))
    fun format(f: DumpFormat) = state.update { it.copy(format = f, message = null) }
    fun secrets(on: Boolean) = state.update { it.copy(includeSecrets = on) }
    fun read() = begin(TagJob(JobKind.Inspect) { ops, session -> val s = ops.read(desk.passwordFor(session.identity.uid), if (session.classic != null) secrets.keyValues() else emptyList()); val k = library.tagFor(s.uid); desk.show(s, k?.name ?: mainRecord(s.records)?.second?.take(60).orEmpty(), k?.id) })
    fun toFile(uri: Uri) { viewModelScope.launch { val u = ui.value; val ok = u.dump?.let { context.writeFile(uri, Dumps.export(it, u.format)) } == true; state.update { it.copy(message = if (ok) R.string.file_saved else R.string.file_failed) } } }
    fun toLibrary(name: String) { viewModelScope.launch { ui.value.dump?.let { library.saveDump(name, it) }; state.update { it.copy(message = R.string.kept_in_library) } } }
}

private fun fileSafe(name: String) = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).ifEmpty { "tag" }

@Composable
fun SaveDumpRoute(vm: SaveDumpViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    val name = tagName(ui.tag)
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { it?.let(vm::toFile) }
    SaveDumpScreen(ui, { nav.back() }, vm::format, vm::secrets, { save.launch(fileSafe(name) + "." + ui.format.extension) }, { vm.toLibrary(name) }) { vm.read(); nav.open(Route.Touch) }
}

@Composable
fun SaveDumpScreen(ui: SaveDumpUi, onBack: () -> Unit = {}, onFormat: (DumpFormat) -> Unit = {}, onSecrets: (Boolean) -> Unit = {}, onFile: () -> Unit = {}, onLibrary: () -> Unit = {}, onRead: () -> Unit = {}) {
    val d = ui.dump
    ToolScreen(
        stringResource(R.string.save_a_dump), onBack, headlineSize = 48.sp, spacing = 10.dp, actions = { if (d != null) RoundButton(D.drawable.ic_contactless, stringResource(R.string.read_other), onRead) },
        bottom = { if (d == null) BigButton(stringResource(D.string.scan_a_tag), onRead, Modifier.fillMaxWidth(), D.drawable.ic_contactless) else ButtonRow { BigButton(stringResource(R.string.save_file), onFile, icon = D.drawable.ic_save, enabled = !ui.hasSecrets || ui.includeSecrets); BigButton(stringResource(R.string.keep_here), onLibrary, icon = D.drawable.ic_bookmarks, tone = Tones.mint, corner = 24.dp) } },
    ) {
        if (d == null) { if (ui.tag == null) EmptyState(D.drawable.ic_download, stringResource(R.string.dump_what), stringResource(R.string.dump_what_text), form = Form.Inspect) else EmptyState(D.drawable.ic_memory, stringResource(R.string.no_dump), stringResource(R.string.no_dump_text), form = Form.Inspect); return@ToolScreen }
        DumpCard(stringResource(R.string.just_read), tagName(ui.tag), d)
        val formats = Dumps.formatsFor(d)
        ConnectedButtons(formats.map { it.name.uppercase() }, formats.indexOf(ui.format), { onFormat(formats[it]) })
        Text(stringResource(when (ui.format) { DumpFormat.Bin -> R.string.f_bin; DumpFormat.Hex -> R.string.f_hex; DumpFormat.Json -> R.string.f_json; DumpFormat.Mct -> R.string.f_mct }), Modifier.padding(horizontal = 6.dp), style = Type.body, color = Tagalong.colors.onSurfaceVariant)
        if (d.unreadable.isNotEmpty()) Note(pluralStringResource(R.plurals.unread_pages, d.unreadable.size, d.unreadable.size), tone = Tones.yellow)
        if (ui.hasSecrets) SwitchRow(stringResource(R.string.include_secrets), ui.includeSecrets, onSecrets, RoundedCornerShape(24.dp), subtitle = stringResource(R.string.include_secrets_text), icon = D.drawable.ic_key, tone = Tones.pink)
        ui.message?.let { AnnouncedText(stringResource(it), style = Type.label) }
    }
}

@Composable
private fun DumpCard(top: String, name: String, d: TagDump) = Card(Modifier.fillMaxWidth(), Tones.yellow, RoundedCornerShape(44.dp)) {
    Box(Modifier.fillMaxWidth()) {
        FormBox(Form.Everyday, Tagalong.extra.secondaryStrong, Modifier.align(Alignment.TopEnd).offset(24.dp, (-30).dp).size(150.dp)) { Symbol(D.drawable.ic_memory, Modifier.offset((-6).dp, 8.dp).size(64.dp)) }
        Column(Modifier.padding(22.dp)) { Text(top, Modifier.fillMaxWidth(0.62f), style = Type.label); Spacer(Modifier.height(30.dp)); FitText(name, Type.button.copy(fontSize = 20.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), Modifier.fillMaxWidth(0.75f), maxLines = 2); Text(d.chip.label + ", " + pluralStringResource(D.plurals.bytes, d.memory.size, d.memory.size), style = Type.label) }
    }
}

// Restore

data class RestoreUi(val dumps: List<SavedDump> = emptyList(), val chosen: SavedDump? = null, val dump: TagDump? = null, val target: TagSnapshot? = null, val backUp: Boolean = true, val badFile: Boolean = false) {
    val fitsTarget get() = target != null && dump != null && target.chip.sharesMapWith(dump.chip) && dump.chip.layout != null
    val sameChip get() = target?.chip == dump?.chip
    val open get() = target != null && target.access != Access.ReadOnly
    val fits get() = dump?.chip?.layout != null
}

@HiltViewModel
class RestoreViewModel @Inject constructor(bench: TagWorkbench, private val desk: ScanDesk, private val library: Library, @ApplicationContext private val context: Context) : JobViewModel(bench) {
    private val state = MutableStateFlow(RestoreUi())
    val ui: StateFlow<RestoreUi> = combine(state, library.dumps) { s, d -> s.copy(dumps = d) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), RestoreUi())
    fun pick(d: SavedDump) { viewModelScope.launch { val dump = library.loadDump(d.id); state.update { it.copy(chosen = d, dump = dump, badFile = dump == null) } } }
    fun file(uri: Uri) { viewModelScope.launch {
        val dump = context.readFile(uri)?.let { b -> runCatching { Dumps.import(b) }.getOrNull() }
        if (dump == null) state.update { it.copy(badFile = true) }
        else { val name = context.fileName(uri); val id = library.saveDump(name, dump); state.update { it.copy(chosen = SavedDump(id, name, dump.chip, dump.memory.size, System.currentTimeMillis()), dump = dump, badFile = false) } }
    } }
    fun backUp(on: Boolean) = state.update { it.copy(backUp = on) }
    fun check() = begin(TagJob(JobKind.Inspect) { ops, session -> val s = ops.read(desk.passwordFor(session.identity.uid)); state.update { it.copy(target = s) } })
    fun restore(copyName: String) {
        val u = ui.value; val dump = u.dump ?: return
        begin(TagJob(JobKind.Restore, writes = true) { ops, session ->
            val uid = session.identity.uid; val password = desk.passwordFor(uid)
            if (u.backUp) try { ops.read(password).takeIf { it.records.isNotEmpty() || it.unreadableContent }?.let { library.keepCopy(it, copyName) } } catch (_: TagProblemException) { }
            ops.restore(dump, WriteOptions(password = password), u.target?.uid)
            state.update { it.copy(target = null) }
            desk.note(HistoryAction.Restore, ops, uid, password)
            WriteReport(0, 0, checked = true, locked = false)
        })
    }
}

@Composable
fun RestoreRoute(vm: RestoreViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::file) }
    val name = stringResource(R.string.before_restore, ui.chosen?.name.orEmpty())
    RestoreScreen(ui, { nav.back() }, { pick.launch(arrayOf("*/*")) }, vm::pick, vm::backUp, { vm.check(); nav.open(Route.Touch) }) { vm.restore(name); nav.open(Route.Touch) }
}

@Composable
fun RestoreScreen(ui: RestoreUi, onBack: () -> Unit = {}, onFile: () -> Unit = {}, onPick: (SavedDump) -> Unit = {}, onBackUp: (Boolean) -> Unit = {}, onCheck: () -> Unit = {}, onRestore: () -> Unit = {}) {
    val t = ui.target; val d = ui.dump
    ToolScreen(
        stringResource(R.string.put_back_title), onBack, spacing = 10.dp, actions = { RoundButton(D.drawable.ic_folder, stringResource(R.string.open_dump), onFile) },
        bottom = if (d == null) null else ({ if (t == null) BigButton(stringResource(R.string.check_tag), onCheck, Modifier.fillMaxWidth(), D.drawable.ic_contactless, enabled = ui.fits) else BigButton(stringResource(R.string.tools_restore), onRestore, Modifier.fillMaxWidth(), D.drawable.ic_upload, enabled = ui.fitsTarget && ui.open) }),
    ) {
        if (ui.badFile) Note(stringResource(R.string.bad_dump), tone = Tones.dangerSoft)
        if (d == null) {
            if (ui.dumps.isEmpty()) EmptyState(D.drawable.ic_upload, stringResource(R.string.no_dumps), stringResource(R.string.no_dumps_text), form = Form.Inspect) { PillButton(stringResource(R.string.open_dump), onFile, icon = D.drawable.ic_folder, tone = Tones.primary) }
            else { SectionTitle(stringResource(R.string.pick_dump), Modifier.padding(start = 4.dp)); Segments(ui.dumps) { s, shape -> ItemRow(s.name, shape, subtitle = s.chip.label + ", " + dayAndTimeText(s.savedAt), onClick = { onPick(s) }, leading = { Badge(Form.Inspect, D.drawable.ic_memory, Tones.yellow) }, trailing = { Chevron() }) } }
            return@ToolScreen
        }
        DumpCard(ui.chosen?.let { stringResource(R.string.saved_at, dayAndTimeText(it.savedAt)) }.orEmpty(), ui.chosen?.name.orEmpty(), d)
        if (!ui.fits) Note(stringResource(R.string.cannot_restore), tone = Tones.yellow)
        SectionTitle(stringResource(R.string.tag_on_phone), Modifier.padding(start = 4.dp, top = 8.dp))
        if (t == null) Text(stringResource(R.string.check_tag_text), Modifier.padding(horizontal = 6.dp), style = Type.body, color = Tagalong.colors.onSurfaceVariant)
        else Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            @Composable fun Line(i: Int, ok: Boolean?, title: String, text: String) = ItemRow(title, segmentShape(i, 3), subtitle = text, leading = { Badge(Form.Everyday, when (ok) { true -> D.drawable.ic_check; false -> D.drawable.ic_close; null -> D.drawable.ic_warning }, when (ok) { true -> Tones.mint; false -> Tones.danger; null -> Tones.yellow }, size = 48.dp) })
            Line(0, ui.fitsTarget, stringResource(if (!ui.fitsTarget) R.string.other_chip else if (ui.sameChip) R.string.same_chip else R.string.same_memory), t.chip.label)
            Line(1, ui.open, stringResource(if (ui.open) R.string.not_locked else R.string.is_locked), stringResource(when (t.access) { Access.ReadOnly -> R.string.is_locked_text; Access.PartlyLocked -> R.string.partly_text; Access.PasswordToRead, Access.PasswordToWrite -> R.string.password_text; else -> R.string.not_locked_text }))
            val n = t.records.size
            if (n > 0 || t.unreadableContent) Line(2, null, if (n > 0) pluralStringResource(R.plurals.old_records, n, n) else stringResource(R.string.old_data), stringResource(R.string.replaced)) else Line(2, true, stringResource(R.string.is_empty), stringResource(R.string.is_empty_text))
        }
        Note(stringResource(R.string.data_only_text), title = stringResource(R.string.data_only))
        SwitchRow(stringResource(R.string.back_up_old), ui.backUp, onBackUp, RoundedCornerShape(24.dp), tone = Tone(Tagalong.colors.surface, Tagalong.colors.onSurface))
    }
}

// Transit

data class TransitUi(val chip: ChipModel? = null, val card: JapanTransit.Card? = null, val showAll: Boolean = false)

@HiltViewModel
class TransitViewModel @Inject constructor(bench: TagWorkbench) : JobViewModel(bench) {
    private val state = MutableStateFlow(TransitUi())
    val ui: StateFlow<TransitUi> = state
    fun read() = begin(TagJob(JobKind.Transit) { ops, _ -> val chip = ops.identify(); val card = ops.readTransit(); state.value = TransitUi(chip, card) })
    fun all() = state.update { it.copy(showAll = !it.showAll) }
}

@Composable
fun TransitRoute(vm: TransitViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    TransitScreen(ui, { nav.back() }, { vm.read(); nav.open(Route.Touch) }, vm::all)
}

@Composable
fun TransitScreen(ui: TransitUi, onBack: () -> Unit = {}, onRead: () -> Unit = {}, onAll: () -> Unit = {}) {
    val c = ui.card
    Screen(spacing = 10.dp, top = { TopRow(onBack) { if (c != null && c.entries.size > 3) RoundButton(D.drawable.ic_history, stringResource(if (ui.showAll) R.string.fewer_trips else R.string.all_trips), onAll) } },
        bottom = { BigButton(stringResource(if (ui.chip == null) R.string.read_card else R.string.read_again), onRead, Modifier.fillMaxWidth(), D.drawable.ic_contactless) }) {
        if (ui.chip == null) { Headline(stringResource(R.string.transit_card)); EmptyState(D.drawable.ic_directions_bus, stringResource(R.string.whats_left), stringResource(R.string.whats_left_text), form = Form.Featured, tone = Tones.mint) }
        else {
            val x = Tagalong.extra
            Card(Modifier.fillMaxWidth(), Tones.green, RoundedCornerShape(48.dp)) { Box(Modifier.fillMaxWidth().heightIn(min = 320.dp)) {
                FormBox(Form.Featured, x.barMint, Modifier.align(Alignment.TopEnd).offset(38.dp, (-40).dp).size(210.dp)) { Symbol(D.drawable.ic_directions_bus, Modifier.offset((-8).dp, 10.dp).size(88.dp), tint = x.codeBackground) }
                Text(if (c != null) stringResource(R.string.japan_card) else ui.chip.label, Modifier.padding(24.dp).fillMaxWidth(0.45f), style = Type.button)
                Column(Modifier.align(Alignment.BottomStart).padding(24.dp).padding(top = 130.dp)) {
                    Text(stringResource(R.string.balance), style = Type.button)
                    FitText(if (c != null) "¥%,d".format(c.balance) else stringResource(R.string.is_private), Type.headline(if (c != null) 72.sp else 46.sp))
                    if (c == null) Text(stringResource(R.string.is_private_text), Modifier.padding(top = 4.dp), style = Type.label)
                }
            } }
            if (c != null && c.entries.isNotEmpty()) {
                SectionTitle(stringResource(R.string.last_trips), Modifier.padding(start = 4.dp, top = 10.dp))
                Segments(if (ui.showAll) c.entries else c.entries.take(3)) { e, shape ->
                    val (title, icon) = when (e.kind) { JapanTransit.Kind.Ride -> R.string.ride to D.drawable.ic_subway; JapanTransit.Kind.Bus -> R.string.bus to D.drawable.ic_directions_bus; JapanTransit.Kind.Purchase -> R.string.purchase to D.drawable.ic_payments; JapanTransit.Kind.TopUp -> R.string.top_up to D.drawable.ic_add }
                    val day = java.util.Calendar.getInstance().apply { clear(); set(e.year, e.month - 1, e.day, 12, 0) }.timeInMillis
                    ItemRow(stringResource(title), shape, subtitle = dayText(day).replaceFirstChar(Char::uppercase), leading = { RowIcon(icon) }, trailing = { e.amount?.let { a -> Text((if (a > 0) "+" else if (a < 0) "−" else "") + "¥%,d".format(kotlin.math.abs(a)), style = Type.item) } })
                }
            }
            Note(stringResource(if (c != null) R.string.transit_note_japan else R.string.transit_note))
        }
    }
}

// Antenna

/** Android reports only whether a tag is there. So the three steps are: nothing, found, and held without a break. */
enum class TouchLevel { None, Found, Steady }
data class AntennaUi(val level: TouchLevel = TouchLevel.None, val x: Float = 0.5f, val y: Float = 0.42f, val reported: Boolean = false, val saved: Boolean = false, val nfc: NfcStatus = NfcStatus.On)

@HiltViewModel
class AntennaViewModel @Inject constructor(bench: TagWorkbench, private val nfc: NfcController, private val settings: SettingsStore) : JobViewModel(bench) {
    private val state = MutableStateFlow(AntennaUi())
    val ui: StateFlow<AntennaUi> = combine(state, nfc.status) { s, n -> s.copy(nfc = n) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AntennaUi())
    init {
        viewModelScope.launch {
            val s = settings.now(); val spot = nfc.antennaSpot()
            if (s.antennaX != null && s.antennaY != null) state.update { it.copy(x = s.antennaX!!, y = s.antennaY!!) } else if (spot != null) state.update { it.copy(x = spot.x, y = spot.y, reported = true) }
        }
        viewModelScope.launch { bench.state.collect { s -> val mine = when (s) { is BenchState.Done -> s.job; is BenchState.Interrupted -> s.job; is BenchState.Failed -> s.job; BenchState.Idle -> null; else -> return@collect }
            if (mine === job && job != null && s !is BenchState.Idle) { state.update { it.copy(level = TouchLevel.None) }; bench.retry() } } }
    }
    fun watch() = begin(TagJob(JobKind.Antenna) { _, session ->
        var steady = 0
        state.update { it.copy(level = TouchLevel.Found) }
        while (session.isPresent()) { delay(200); if (++steady == 8) state.update { it.copy(level = TouchLevel.Steady) } }
        null
    })
    fun stop() { job?.let(bench::cancel) }
    fun move(x: Float, y: Float) = state.update { it.copy(x = x.coerceIn(0.1f, 0.9f), y = y.coerceIn(0.06f, 0.94f), reported = false, saved = false) }
    fun save() { viewModelScope.launch { val u = state.value; settings.update { it.copy(antennaX = u.x, antennaY = u.y) }; state.update { it.copy(saved = true) } } }
}

@Composable
fun AntennaRoute(vm: AntennaViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    DisposableEffect(Unit) { vm.watch(); onDispose { vm.stop() } }
    AntennaScreen(ui, { nav.back() }, vm::move, vm::save)
}

@Composable
fun AntennaScreen(ui: AntennaUi, onBack: () -> Unit = {}, onMove: (Float, Float) -> Unit = { _, _ -> }, onSave: () -> Unit = {}) {
    val haptics = LocalHaptics.current
    LaunchedEffect(ui.level) { when (ui.level) { TouchLevel.Found -> haptics.tick(); TouchLevel.Steady -> haptics.strike(); TouchLevel.None -> Unit } }
    val p = Tones.pink
    val soft = Tone(lerp(p.container, Color.White, 0.45f), p.content)
    Screen(background = p.container, contentColor = p.content, spacing = 12.dp, top = { TopRow(onBack, tone = soft) }, bottom = { BigButton(stringResource(if (ui.saved) R.string.remembered else R.string.remember_spot), onSave, Modifier.fillMaxWidth(), D.drawable.ic_check, Tones.onPink) }) {
        val y = Tones.yellow
        val about = stringResource(R.string.phone_about)
        val up = stringResource(R.string.tools_move_up); val down = stringResource(R.string.tools_move_down)
        val now by rememberUpdatedState(ui)
        Box(Modifier.fillMaxWidth(), Alignment.Center) {
            Box(Modifier.size(214.dp, 380.dp).background(p.content, RoundedCornerShape(48.dp)).pointerInput(Unit) { detectTapGestures { onMove(it.x / size.width, it.y / size.height) } }
                .semantics { contentDescription = about; customActions = listOf(CustomAccessibilityAction(up) { onMove(now.x, now.y - 0.1f); true }, CustomAccessibilityAction(down) { onMove(now.x, now.y + 0.1f); true }) }) {
                Column(Modifier.padding(26.dp, 24.dp).background(lerp(p.content, p.container, 0.24f), RoundedCornerShape(30.dp)).padding(14.dp, 12.dp), Arrangement.spacedBy(8.dp)) { repeat(2) { Box(Modifier.size(34.dp).background(p.container, CircleShape)) } }
                val halo = if (ui.level == TouchLevel.None) 0f else if (ui.level == TouchLevel.Found) 0.25f else 0.45f
                FormBox(Form.Waiting, y.container.copy(alpha = halo), Modifier.offset(214.dp * ui.x - 95.dp, 380.dp * ui.y - 95.dp).requiredSize(190.dp))
                FormBox(Form.Everyday, y.container, Modifier.offset(214.dp * ui.x - 65.dp, 380.dp * ui.y - 65.dp).requiredSize(130.dp)) { Symbol(D.drawable.ic_nfc, Modifier.size(56.dp), tint = y.content) }
            }
        }
        Headline(stringResource(when (ui.level) { TouchLevel.None -> R.string.looking; TouchLevel.Found -> R.string.found_it; TouchLevel.Steady -> R.string.right_there }), size = 54.sp, color = p.content, maxLines = 1)
        AnnouncedText(stringResource(when (ui.level) { TouchLevel.None -> if (ui.reported) R.string.looking_reported else R.string.looking_text; TouchLevel.Found -> R.string.found_text; TouchLevel.Steady -> R.string.steady_text }))
        if (ui.nfc != NfcStatus.On) Note(stringResource(if (ui.nfc == NfcStatus.Off) R.string.tools_nfc_is_off else R.string.nfc_missing), tone = soft)
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
            listOf(R.string.step_none to 34.dp, R.string.step_found to 58.dp, R.string.step_steady to 84.dp).forEachIndexed { i, (label, h) ->
                val on = i <= ui.level.ordinal
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { selected = i == ui.level.ordinal }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height(h).background(if (on) p.content else Tagalong.extra.tertiaryStrong, RoundedCornerShape(18.dp)), Alignment.Center) { if (i == ui.level.ordinal) Symbol(D.drawable.ic_check, Modifier.size(20.dp), tint = p.container) }
                    Text(stringResource(label), Modifier.padding(top = 4.dp), style = Type.small)
                }
            }
        }
        Text(stringResource(R.string.antenna_honest), style = Type.small)
    }
}
