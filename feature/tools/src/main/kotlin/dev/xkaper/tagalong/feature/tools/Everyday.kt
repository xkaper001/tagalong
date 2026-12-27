package dev.xkaper.tagalong.feature.tools

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Reads a file the user picked, up to [max] bytes. */
internal suspend fun Context.readFile(uri: Uri, max: Int = 4_000_000): ByteArray? = withContext(Dispatchers.IO) {
    runCatching { contentResolver.openInputStream(uri)!!.use { s ->
        val out = java.io.ByteArrayOutputStream(); val part = ByteArray(16_384)
        while (true) { val n = s.read(part); if (n < 0) break; out.write(part, 0, n); require(out.size() <= max) }
        out.toByteArray()
    } }.getOrNull()
}
internal suspend fun Context.writeFile(uri: Uri, bytes: ByteArray): Boolean = withContext(Dispatchers.IO) { runCatching { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) } }.isSuccess }
internal suspend fun Context.fileName(uri: Uri): String = withContext(Dispatchers.IO) {
    runCatching { contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/').orEmpty()
}

@Composable
internal fun tagName(t: CurrentTag?): String = t?.name?.ifBlank { null } ?: t?.snapshot?.chip?.label ?: stringResource(R.string.tools_no_tag)

/** Pick one of the saved tags. */
@Composable
internal fun TagPicker(tags: List<SavedTag>, onClose: () -> Unit, onScan: () -> Unit, onPick: (Long) -> Unit) = Sheet(onClose, stringResource(R.string.pick_tag)) {
    BigButton(stringResource(D.string.scan_a_tag), onScan, Modifier.fillMaxWidth(), D.drawable.ic_contactless)
    Segments(tags) { t, shape -> ItemRow(t.name.ifBlank { t.chip.label }, shape, subtitle = t.chip.label, onClick = { onPick(t.id) }, leading = { Badge(t.mainType.form, t.mainType.icon, t.mainType.tone()) }) }
}

// Copy

data class CopyUi(val source: CurrentTag? = null, val memory: Boolean = false, val done: Int = 0, val total: Int = 1, val repeated: Boolean = false, val tags: List<SavedTag> = emptyList()) {
    val canCopyMemory get() = source?.snapshot?.dump?.chip?.layout != null
    val hidden get() = source?.snapshot?.dump?.let { d -> d.chip.layout?.let { l -> d.unreadable.any { it in l.firstUserPage..l.lastUserPage } } } == true
    val ready get() = source != null && done < total && (if (memory) canCopyMemory && !hidden else source.snapshot.records.isNotEmpty())
}

@HiltViewModel
class CopyViewModel @Inject constructor(bench: TagWorkbench, private val desk: ScanDesk, private val library: Library) : JobViewModel(bench) {
    private val state = MutableStateFlow(CopyUi())
    private val seen = HashSet<String>()
    val ui: StateFlow<CopyUi> = combine(state, desk.current, library.tags) { s, t, l -> s.copy(source = if (s.done > 0) s.source ?: t else t, tags = l) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CopyUi(desk.current.value))

    fun mode(memory: Boolean) = state.update { it.copy(memory = memory) }
    fun total(n: Int) = state.update { it.copy(total = n.coerceIn(maxOf(1, it.done), 99)) }
    fun restart() { seen.clear(); state.update { CopyUi(memory = it.memory, total = it.total) } }
    fun pick(id: Long) { viewModelScope.launch { desk.showSaved(id); restart() } }
    fun scan() { restart(); begin(desk.readJob()) }
    fun copy() {
        val u = ui.value; val s = u.source ?: return
        state.update { it.copy(source = s, repeated = false) }
        begin(TagJob(JobKind.Copy, writes = true, recordCount = s.snapshot.records.size) { ops, session ->
            val uid = session.identity.uid
            // The original, or a tag that already got its copy, is left alone. A kept copy may go back to its own tag.
            if (!s.kept && uid.contentEquals(s.snapshot.uid) || uid.toHex() in seen) { state.update { it.copy(repeated = true) }; return@TagJob null }
            val password = desk.passwordFor(uid)
            if (u.memory) ops.restore(s.snapshot.dump!!, WriteOptions(password = password)) else ops.write(s.snapshot.records, WriteOptions(password = password))
            seen += uid.toHex()
            state.update { it.copy(done = it.done + 1) }
            desk.note(HistoryAction.Copy, ops, uid, password)
        })
    }
}

@Composable
fun CopyRoute(vm: CopyViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    CopyScreen(ui, { nav.back() }, vm::mode, vm::total, { vm.copy(); nav.open(Route.Touch) }, vm::restart, vm::pick) { vm.scan(); nav.open(Route.Touch) }
}

@Composable
fun CopyScreen(ui: CopyUi, onBack: () -> Unit = {}, onMode: (Boolean) -> Unit = {}, onTotal: (Int) -> Unit = {}, onCopy: () -> Unit = {}, onRestart: () -> Unit = {}, onPick: (Long) -> Unit = {}, onScan: () -> Unit = {}) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val finished = ui.done >= ui.total
    ToolScreen(
        stringResource(if (finished) R.string.all_copied else R.string.copying), onBack, headlineMaxLines = 1, spacing = 12.dp,
        actions = { RoundButton(D.drawable.ic_upload, stringResource(R.string.pick_tag), { picking = true }); MoreMenu(listOf(MenuEntry(stringResource(R.string.tools_start_over), D.drawable.ic_restart_alt, onClick = onRestart))) },
        bottom = { ButtonRow {
            if (finished) BigButton(stringResource(R.string.tools_start_over), onRestart, icon = D.drawable.ic_restart_alt) else BigButton(stringResource(R.string.copy_tag_n, ui.done + 1), onCopy, icon = D.drawable.ic_contactless, enabled = ui.ready)
            BigButton(stringResource(if (finished) D.string.done else R.string.tools_stop), onBack, tone = Tones.quiet, corner = 24.dp)
        } },
    ) {
        if (ui.source == null) { EmptyState(D.drawable.ic_content_copy, stringResource(R.string.copy_what), stringResource(R.string.copy_what_text), form = Form.Everyday) { PillButton(stringResource(R.string.pick_tag), { picking = true }, tone = Tones.primary) }; }
        else {
            val type = mainRecord(ui.source.snapshot.records)?.first
            BoxWithConstraints(Modifier.fillMaxWidth(), Alignment.Center) {
                val w = minOf(maxWidth, 360.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(-(w * 0.03f))) {
                    Column(Modifier.width(w * 0.5f), horizontalAlignment = Alignment.CenterHorizontally) {
                        val y = Tones.yellow
                        FormBox(Form.Everyday, y.container, Modifier.size(w * 0.48f)) { Symbol(type.icon, Modifier.size(w * 0.24f), tint = y.content) }
                        Text(tagName(ui.source), Modifier.padding(top = 8.dp), style = Type.item, textAlign = TextAlign.Center)
                    }
                    Column(Modifier.width(w * 0.5f), horizontalAlignment = Alignment.CenterHorizontally) {
                        val p = Tones.pink
                        FormBox(Form.Waiting, p.container, Modifier.size(w * 0.48f)) { Symbol(D.drawable.ic_nfc, Modifier.size(w * 0.22f), tint = p.content) }
                        Text(stringResource(R.string.next_tag), Modifier.padding(top = 8.dp), style = Type.item, textAlign = TextAlign.Center)
                    }
                }
                val g = Tones.primary
                Box(Modifier.align(Alignment.TopCenter).offset(y = w * 0.155f).size(w * 0.17f).background(g.container, CircleShape), Alignment.Center) { Symbol(D.drawable.ic_arrow_forward, Modifier.size(w * 0.09f), tint = g.content) }
            }
            ConnectedButtons(listOf(stringResource(R.string.records), stringResource(R.string.all_memory)), if (ui.memory) 1 else 0, { onMode(it == 1) })
            if (ui.memory && !ui.canCopyMemory) Note(stringResource(R.string.no_memory_copy), tone = Tones.yellow)
            else if (ui.memory && ui.hidden) Note(stringResource(R.string.hidden_memory), tone = Tones.yellow)
            else if (!ui.memory && ui.source.snapshot.records.isEmpty()) Note(stringResource(R.string.nothing_to_copy), tone = Tones.yellow)
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(36.dp)) {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FitText(stringResource(R.string.n_of_m, ui.done, ui.total), Type.headline(32.sp), Modifier.weight(1f), Tagalong.colors.primary)
                        RoundButton(D.drawable.ic_remove, stringResource(R.string.fewer), { onTotal(ui.total - 1) }, enabled = ui.total > maxOf(1, ui.done)); Spacer(Modifier.width(4.dp)); RoundButton(D.drawable.ic_add, stringResource(R.string.more_tags), { onTotal(ui.total + 1) })
                    }
                    Progress(ui.done, ui.total)
                }
            }
            if (ui.repeated) AnnouncedText(stringResource(R.string.same_tag), style = Type.label, urgent = true)
            Text(stringResource(if (ui.memory) R.string.serial_stays_memory else R.string.serial_stays), Modifier.padding(horizontal = 6.dp), style = Type.body, color = Tagalong.colors.onSurfaceVariant)
        }
    }
    if (picking) TagPicker(ui.tags, { picking = false }, { picking = false; onScan() }) { picking = false; onPick(it) }
}

/** One small shape per tag. Done ones carry a check, the next one waits. */
@Composable
private fun Progress(done: Int, total: Int) {
    val forms = listOf(Form.Everyday, Form.Protect, Form.Inspect, Form.Featured)
    val text = stringResource(R.string.n_of_m, done, total)
    FlowRow(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = text }, Arrangement.SpaceBetween, Arrangement.spacedBy(12.dp), maxItemsInEachRow = 5) {
        repeat(minOf(total, 30)) { i ->
            when { i < done -> Badge(forms[i % 4], D.drawable.ic_check, Tones.primary, size = 48.dp); i == done -> Badge(Form.Waiting, D.drawable.ic_contactless, Tones.pink, size = 48.dp); else -> FormBox(forms[i % 4], Tagalong.colors.surfaceContainerHigh, Modifier.size(48.dp)) }
        }
        val gaps = (5 - minOf(total, 30) % 5) % 5
        repeat(gaps) { Spacer(Modifier.size(48.dp)) }
    }
}

// Write many

data class BatchUi(val batch: Batch? = null, val build: Build = Build(), val problem: Int? = null)

@HiltViewModel
class BatchViewModel @Inject constructor(bench: TagWorkbench, private val desk: ScanDesk, private val library: Library, @ApplicationContext private val context: Context) : JobViewModel(bench) {
    private val batch = MutableStateFlow<Batch?>(null)
    private val problem = MutableStateFlow<Int?>(null)
    val ui: StateFlow<BatchUi> = combine(batch, desk.build, problem) { b, d, p -> BatchUi(b, d, p) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BatchUi())
    init { viewModelScope.launch { batch.value = library.note(NOTE)?.let(Batch::fromJson) } }

    private fun set(b: Batch?) { batch.value = b; viewModelScope.launch { if (b == null) library.removeNote(NOTE) else library.putNote(NOTE, b.toJson()) } }
    fun change(f: (Batch) -> Batch) { batch.value?.let { set(f(it)) } }
    fun discard() = set(null)
    fun same(copies: Int) { val d = desk.build.value.drafts.filter { RecordCodec.problems(it).isEmpty() }.ifEmpty { return }; set(Batch(RecordCodec.summary(d.first()).take(60), sameNdef = NdefCodec.encode(d.map(RecordCodec::encode)).toHex(), copies = copies)) }
    fun load(uri: Uri) { viewModelScope.launch {
        val table = context.readFile(uri)?.decodeToString()?.let(Csv::parse)
        if (table == null || table.rows.isEmpty() || table.rows.size > Batch.MAX_ROWS) { problem.value = R.string.csv_bad; return@launch }
        problem.value = null
        set(Batch(context.fileName(uri), table.header, table.rows, CsvMapper.guess(table)))
    } }
    fun skip() = change { b -> b.next?.let { b.copy(skipped = b.skipped + it) } ?: b }
    fun write() {
        val b = batch.value ?: return; val i = b.next ?: return; val records = b.records(i) ?: return
        begin(TagJob(JobKind.Batch, writes = true, recordCount = records.size) { ops, session ->
            val password = desk.passwordFor(session.identity.uid)
            ops.write(records, WriteOptions(lockAfter = b.lock, password = password))
            change { it.copy(done = it.done + i) }
            desk.note(HistoryAction.Write, ops, session.identity.uid, password)
        })
    }
    private companion object { const val NOTE = "batch" }
}

@Composable
fun WriteManyRoute(vm: BatchViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::load) }
    WriteManyScreen(ui, { nav.back() }, { pick.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel", "application/octet-stream")) }, vm::same, vm::change, vm::skip, { vm.write(); nav.open(Route.Touch) }, vm::discard) { nav.open(Route.Compose()) }
}

@Composable
fun WriteManyScreen(ui: BatchUi, onBack: () -> Unit = {}, onFile: () -> Unit = {}, onSame: (Int) -> Unit = {}, onChange: ((Batch) -> Batch) -> Unit = {}, onSkip: () -> Unit = {}, onWrite: () -> Unit = {}, onDiscard: () -> Unit = {}, onBuild: () -> Unit = {}) {
    val b = ui.batch
    var mapping by rememberSaveable { mutableStateOf<Int?>(null) }
    var discarding by rememberSaveable { mutableStateOf(false) }
    val next = b?.next
    val good = next != null && b.records(next) != null
    ToolScreen(
        when { b == null -> stringResource(R.string.tools_write_many); next == null -> stringResource(R.string.batch_done); else -> pluralStringResource(R.plurals.tags_one_go, b.total, b.total) }, onBack, subtitle = b?.name, spacing = 8.dp,
        actions = { RoundButton(D.drawable.ic_upload, stringResource(R.string.open_csv), onFile); if (b != null) RoundButton(D.drawable.ic_delete, stringResource(R.string.drop_batch), { discarding = true }) },
        bottom = if (b == null) null else ({
            if (next == null) BigButton(stringResource(R.string.new_batch), onDiscard, Modifier.fillMaxWidth(), D.drawable.ic_add)
            else if (b.lock && good) { HoldButton(stringResource(R.string.hold_write_lock_n, next + 1), stringResource(R.string.tools_lock_title), stringResource(R.string.tools_lock_text), stringResource(R.string.tools_lock_confirm), onWrite, icon = D.drawable.ic_lock); BigButton(stringResource(R.string.skip), onSkip, Modifier.fillMaxWidth(), tone = Tones.quiet, minHeight = 52.dp) }
            else ButtonRow { BigButton(stringResource(R.string.write_tag_n, next + 1), onWrite, icon = D.drawable.ic_contactless, enabled = good); BigButton(stringResource(R.string.skip), onSkip, tone = Tones.quiet, corner = 24.dp) }
        }),
    ) {
        ui.problem?.let { Note(stringResource(it), tone = Tones.dangerSoft) }
        if (b == null) { StartBatch(ui.build, onFile, onSame, onBuild); return@ToolScreen }
        if (b.sameNdef == null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 2) {
            b.header.forEachIndexed { i, h ->
                val m = b.mappings.firstOrNull { it.column == i }
                val tone = m?.type?.tone() ?: Tones.quiet
                Card(Modifier.weight(1f), tone, RoundedCornerShape(30.dp), { mapping = i }) {
                    Column(Modifier.fillMaxWidth().padding(16.dp, 12.dp)) {
                        Text(stringResource(R.string.column), style = Type.small); FitText(h.ifBlank { "${i + 1}" }, Type.button)
                        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) { Symbol(if (m == null) D.drawable.ic_close else D.drawable.ic_arrow_forward, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); FitText(m?.type?.let { stringResource(it.look.label) } ?: stringResource(R.string.not_used), Type.label) }
                    }
                }
            }
        }
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(34.dp)) { Column(Modifier.padding(18.dp, 14.dp)) {
            FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { AnnouncedText(stringResource(R.string.n_written, b.done.size) + if (b.skipped.isNotEmpty()) ", " + stringResource(R.string.n_skipped, b.skipped.size) else "", style = Type.item); Text(stringResource(R.string.n_to_go, b.left), style = Type.label, color = Tagalong.colors.onSurfaceVariant) }
            WavyBar((b.done.size + b.skipped.size) / b.total.coerceAtLeast(1).toFloat(), Modifier.padding(top = 8.dp))
        } }
        if (b.sameNdef == null) {
            // A window around the next tag, so a file with thousands of rows stays quick.
            val from = ((next ?: b.total) - 2).coerceIn(0, maxOf(0, b.total - 8)); val shown = (from until minOf(from + 8, b.total)).toList()
            Segments(shown) { i, shape ->
                val drafts = CsvMapper.drafts(b.rows[i], b.mappings)
                val texts = drafts.sortedBy { it.type != RecordType.Text }.map(RecordCodec::summary)
                val bad = b.records(i) == null
                ItemRow(
                    texts.firstOrNull() ?: stringResource(R.string.empty_row), shape, subtitle = when { bad -> stringResource(R.string.bad_row); i == next -> stringResource(R.string.touch_next); i in b.skipped -> stringResource(R.string.skipped); else -> texts.drop(1).joinToString(", ").ifEmpty { null } },
                    leading = { Text("${i + 1}", style = Type.cardTitle, color = Tagalong.colors.primary) },
                    trailing = { when { i in b.done -> Badge(Form.Everyday, D.drawable.ic_check, Tones.primary, size = 32.dp); bad -> Symbol(D.drawable.ic_warning, label = stringResource(R.string.bad_row), tint = Tagalong.colors.error); i == next -> Badge(Form.Waiting, D.drawable.ic_nfc, Tones.pink, size = 32.dp) } },
                )
            }
            if (b.total > 8) Text(stringResource(R.string.showing, from + 1, from + shown.size, b.total), Modifier.padding(horizontal = 6.dp), style = Type.small, color = Tagalong.colors.onSurfaceVariant)
        }
        SwitchRow(stringResource(R.string.lock_each), b.lock, { v -> onChange { it.copy(lock = v) } }, RoundedCornerShape(24.dp), tone = Tone(Tagalong.colors.surface, Tagalong.colors.onSurface))
    }
    mapping?.let { col ->
        val now = b?.mappings?.firstOrNull { it.column == col }?.type
        Sheet({ mapping = null }, stringResource(R.string.column_becomes, b?.header?.getOrNull(col).orEmpty())) {
            Segments(CsvMapper.simpleTypes + listOf<RecordType?>(null)) { t, shape -> ItemRow(t?.let { stringResource(it.look.label) } ?: stringResource(R.string.not_used), shape, onClick = {
                mapping = null
                onChange { o -> o.copy(mappings = (o.mappings.filter { it.column != col } + listOfNotNull(t?.let { ColumnMapping(col, it, CsvMapper.mainField(it)) })).sortedBy { it.column }) }
            }, leading = { if (t != null) Badge(t.form, t.icon, t.tone()) else RowIcon(D.drawable.ic_close) }, trailing = { if (t == now) Symbol(D.drawable.ic_check) }) }
        }
    }
    if (discarding) ConfirmDialog(stringResource(R.string.drop_batch), stringResource(R.string.drop_batch_text), stringResource(D.string.clear), { discarding = false; onDiscard() }, { discarding = false }, danger = true)
}

@Composable
private fun StartBatch(build: Build, onFile: () -> Unit, onSame: (Int) -> Unit, onBuild: () -> Unit) {
    var copies by rememberSaveable { mutableIntStateOf(10) }
    val good = build.drafts.isNotEmpty() && build.drafts.all { RecordCodec.problems(it).isEmpty() }
    Card(Modifier.fillMaxWidth(), Tones.mint, RoundedCornerShape(36.dp)) { Column(Modifier.padding(20.dp), Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.from_csv), style = Type.cardTitle); Text(stringResource(R.string.from_csv_text), style = Type.body); BigButton(stringResource(R.string.open_csv), onFile, icon = D.drawable.ic_upload, tone = Tones.green, minHeight = 54.dp)
    } }
    Card(Modifier.fillMaxWidth(), Tones.yellow, RoundedCornerShape(36.dp)) { Column(Modifier.padding(20.dp), Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.same_many), style = Type.cardTitle)
        Text(if (good) stringResource(R.string.same_ready, build.drafts.joinToString(", ") { RecordCodec.summary(it) }.take(120)) else stringResource(R.string.same_build), style = Type.body)
        if (good) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RoundButton(D.drawable.ic_remove, stringResource(R.string.fewer), { copies = (copies - 1).coerceAtLeast(1) }, tone = Tones.onYellow); Text(pluralStringResource(R.plurals.tags, copies, copies), Modifier.widthIn(min = 80.dp), style = Type.button, textAlign = TextAlign.Center); RoundButton(D.drawable.ic_add, stringResource(R.string.more_tags), { copies = (copies + 1).coerceAtMost(999) }, tone = Tones.onYellow)
        }
        BigButton(stringResource(if (good) R.string.start else R.string.build_first), { if (good) onSame(copies) else onBuild() }, icon = if (good) D.drawable.ic_layers else D.drawable.ic_edit_square, tone = Tones.onYellow, minHeight = 54.dp)
    } }
}

// Erase, format and wipe

data class EraseUi(val tag: CurrentTag? = null, val mode: Int = 0, val keepCopy: Boolean = true, val saved: Boolean = false, val saveFailed: Boolean = false)

@HiltViewModel
class EraseViewModel @Inject constructor(bench: TagWorkbench, private val desk: ScanDesk, private val library: Library) : JobViewModel(bench) {
    private val state = MutableStateFlow(EraseUi())
    private var started = false
    /** The content "Save a copy now" was pressed for, and whether that worked. Another tag starts anew. */
    private val saved = MutableStateFlow<Pair<TagSnapshot, Boolean>?>(null)
    val ui: StateFlow<EraseUi> = combine(state, desk.current, saved) { s, t, k -> val mine = k?.takeIf { it.first === t?.snapshot }?.second; s.copy(tag = t, saved = mine == true, saveFailed = mine == false) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), EraseUi(desk.current.value))
    fun open(mode: Int) { if (!started) { started = true; state.update { it.copy(mode = mode) } } }
    fun mode(m: Int) = state.update { it.copy(mode = m) }
    fun keepCopy(on: Boolean) = state.update { it.copy(keepCopy = on) }
    fun saveNow(name: String) {
        val s = desk.current.value?.snapshot ?: return
        if (ui.value.saved) return
        viewModelScope.launch { saved.value = s to (runCatching { library.keepCopy(s, name) }.getOrNull() == true) }
    }
    fun erase(copyName: String) {
        val u = ui.value
        val kind = listOf(JobKind.Erase, JobKind.Format, JobKind.Wipe)[u.mode]
        val copy = CopyFirst(library, copyName)
        begin(TagJob(kind, writes = true) { ops, session ->
            val uid = session.identity.uid
            val password = desk.passwordFor(uid)
            if (u.keepCopy) copy.keep(ops, uid, password)
            val checked = if (u.mode == 2) { ops.wipe(password); true } else ops.erase(password).checked
            desk.note(listOf(HistoryAction.Erase, HistoryAction.Format, HistoryAction.Wipe)[u.mode], ops, uid, password)
            WriteReport(0, 0, checked, locked = false)
        })
    }
}

@Composable
fun EraseRoute(mode: Int, vm: EraseViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    LaunchedEffect(mode) { vm.open(mode) }
    val name = stringResource(R.string.before_erase, tagName(ui.tag).takeIf { ui.tag != null } ?: stringResource(R.string.tools_a_tag))
    EraseScreen(ui, { nav.back() }, vm::mode, vm::keepCopy, { vm.saveNow(name) }) { vm.erase(name); nav.open(Route.Touch) }
}

@Composable
fun EraseScreen(ui: EraseUi, onBack: () -> Unit = {}, onMode: (Int) -> Unit = {}, onKeep: (Boolean) -> Unit = {}, onSaveNow: () -> Unit = {}, onErase: () -> Unit = {}) {
    val s = ui.tag?.snapshot
    var asking by rememberSaveable { mutableStateOf(false) }
    ToolScreen(
        stringResource(R.string.wipe_clean), onBack, subtitle = if (ui.tag != null) tagName(ui.tag) else stringResource(R.string.any_tag), spacing = 12.dp,
        corner = { Box(Modifier.size(104.dp, 156.dp)) { FormBox(Form.Protect, Tones.yellow.container, Modifier.requiredSize(156.dp).offset(x = 26.dp)); Badge(Form.Moment, D.drawable.ic_ink_eraser, Tones.green, Modifier.align(Alignment.BottomCenter).offset(x = 6.dp, y = 8.dp), size = 92.dp) } },
        bottom = { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton(stringResource(listOf(R.string.erase_tag, R.string.format_tag, R.string.wipe_tag)[ui.mode]), { asking = true }, Modifier.weight(1f), listOf(D.drawable.ic_ink_eraser, D.drawable.ic_mop, D.drawable.ic_restart_alt)[ui.mode], Tones.danger)
            if (s != null && (s.records.isNotEmpty() || s.dump != null)) SideButton(if (ui.saved) D.drawable.ic_check else D.drawable.ic_save, stringResource(if (ui.saved) R.string.copy_saved else R.string.save_copy), onSaveNow)
        } },
    ) {
        ConnectedButtons(listOf(stringResource(R.string.records), stringResource(R.string.format), stringResource(R.string.wipe_all)), ui.mode, onMode)
        val n = s?.records?.size
        Text(when (ui.mode) { 0 -> if (n != null && n > 0) pluralStringResource(R.plurals.removes, n, n) else stringResource(R.string.removes_all); 1 -> stringResource(R.string.format_text); else -> stringResource(R.string.wipe_text) }, Modifier.padding(horizontal = 4.dp), style = Type.lead)
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val gone = Tone(Tagalong.colors.errorContainer, Tagalong.colors.onErrorContainer)
            ItemRow(if (n != null) pluralStringResource(D.plurals.records, n, n) else stringResource(R.string.every_record), segmentShape(0, 3), subtitle = if (s != null) stringResource(R.string.goes_away_bytes, pluralStringResource(D.plurals.bytes, s.usedBytes, s.usedBytes)) else stringResource(R.string.goes_away), leading = { Badge(Form.Everyday, D.drawable.ic_close, gone, size = 48.dp) })
            ItemRow(stringResource(R.string.password_setup), segmentShape(1, 3), subtitle = stringResource(R.string.stays), leading = { Badge(Form.Everyday, D.drawable.ic_check, Tones.mint, size = 48.dp) })
            ItemRow(stringResource(R.string.tools_serial), segmentShape(2, 3), subtitle = stringResource(R.string.never_erased), leading = { Badge(Form.Everyday, D.drawable.ic_check, Tones.mint, size = 48.dp) })
        }
        SwitchRow(stringResource(R.string.keep_copy), ui.keepCopy, onKeep, RoundedCornerShape(24.dp), subtitle = stringResource(R.string.keep_copy_text), icon = D.drawable.ic_save, tone = Tone(Tagalong.colors.surfaceContainer, Tagalong.colors.onSurface))
        if (ui.saveFailed) AnnouncedText(stringResource(R.string.copy_failed), style = Type.label, urgent = true)
    }
    if (asking) ConfirmDialog(stringResource(listOf(R.string.erase_title, R.string.format_title, R.string.wipe_title)[ui.mode]), stringResource(if (ui.keepCopy) R.string.erase_text_copy else R.string.erase_text_nocopy), stringResource(listOf(R.string.erase_tag, R.string.format_tag, R.string.wipe_tag)[ui.mode]), { asking = false; onErase() }, { asking = false }, danger = true)
}

// Compare

data class CompareUi(val left: CurrentTag? = null, val right: CurrentTag? = null, val tags: List<SavedTag> = emptyList()) {
    val records: List<Difference> get() = if (left == null || right == null) emptyList() else Comparison.records(left.snapshot.records, right.snapshot.records)
    val tapsDiffer get() = left?.snapshot?.taps != null && right?.snapshot?.taps != null && left.snapshot.taps != right.snapshot.taps
    val pages: List<Int> get() { val l = left?.snapshot?.dump; val r = right?.snapshot?.dump; return if (l != null && r != null && l.chip.sharesMapWith(r.chip) && l.unitSize == r.unitSize) Comparison.pages(l, r) else emptyList() }
    val count get() = records.count { it is Difference.Changed } + if (tapsDiffer) 1 else 0
}

@HiltViewModel
class CompareViewModel @Inject constructor(bench: TagWorkbench, private val desk: ScanDesk, private val library: Library) : JobViewModel(bench) {
    private val right = MutableStateFlow<CurrentTag?>(null)
    val ui: StateFlow<CompareUi> = combine(desk.current, right, library.tags) { l, r, t -> CompareUi(l, r, t) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CompareUi(desk.current.value))
    fun pick(id: Long, isRight: Boolean) { viewModelScope.launch { val s = library.load(id) ?: return@launch; val name = library.tag(id)?.name.orEmpty(); if (isRight) right.value = CurrentTag(s, name, id) else desk.showSaved(id) } }
    fun scan(isRight: Boolean) = begin(TagJob(JobKind.Inspect) { ops, session ->
        val s = ops.read(desk.passwordFor(session.identity.uid))
        val known = library.tagFor(s.uid)
        val name = known?.name ?: mainRecord(s.records)?.second?.take(60).orEmpty()
        if (isRight) right.value = CurrentTag(s, name, known?.id) else desk.show(s, name, known?.id)
    })
}

@Composable
fun CompareRoute(vm: CompareViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    val context = androidx.compose.ui.platform.LocalContext.current
    CompareScreen(ui, { nav.back() }, vm::pick, { vm.scan(it); nav.open(Route.Touch) }, { nav.open(Route.Copy) }) { text -> shareText(context, text) }
}

internal fun shareText(c: Context, text: String) { c.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text), null)) }

@Composable
fun CompareScreen(ui: CompareUi, onBack: () -> Unit = {}, onPick: (Long, Boolean) -> Unit = { _, _ -> }, onScan: (Boolean) -> Unit = {}, onMatch: () -> Unit = {}, onShare: (String) -> Unit = {}) {
    var picking by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val both = ui.left != null && ui.right != null
    val title = if (!both) stringResource(R.string.compare_two) else if (ui.count == 0) stringResource(R.string.the_same) else pluralStringResource(R.plurals.things_differ, ui.count, ui.count)
    val leftName = tagName(ui.left); val rightName = tagName(ui.right)
    ToolScreen(
        title, onBack, spacing = 8.dp, actions = { if (both) RoundButton(D.drawable.ic_share, stringResource(D.string.share), { onShare("$leftName / $rightName\n" + title.replace('\n', ' ') + ui.records.joinToString("") { d -> when (d) { is Difference.Same -> "\n= ${d.value}"; is Difference.Changed -> "\n${d.left ?: "–"} / ${d.right ?: "–"}" } }) }) },
        bottom = if (!both) null else ({ Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { BigButton(stringResource(R.string.make_match), onMatch, Modifier.weight(1f), D.drawable.ic_content_copy, enabled = ui.left!!.snapshot.records.isNotEmpty() && ui.records.any { it is Difference.Changed }); SideButton(D.drawable.ic_contactless, stringResource(R.string.scan_second), { onScan(true) }) } }),
    ) {
        Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(6.dp)) {
            listOf(ui.left to false, ui.right to true).forEach { (t, isRight) ->
                val tone = if (isRight) Tones.pink else Tones.yellow
                val shape = if (isRight) RoundedCornerShape(12.dp, 44.dp, 44.dp, 12.dp) else RoundedCornerShape(44.dp, 12.dp, 12.dp, 44.dp)
                Card(Modifier.weight(1f).fillMaxHeight(), tone, shape, { picking = isRight }) { Column(Modifier.padding(18.dp)) {
                    Badge(if (isRight) Form.Featured else Form.Protect, if (t == null) D.drawable.ic_add else mainRecord(t.snapshot.records)?.first.icon, Tone(tone.content, tone.container), size = 54.dp)
                    Spacer(Modifier.height(20.dp)); FitText(if (t == null) stringResource(R.string.pick_one) else tagName(t), Type.button, maxLines = 2); Text(t?.snapshot?.chip?.label ?: stringResource(R.string.tap_to_pick), style = Type.small)
                } }
            }
        }
        if (both) {
            ui.records.filterIsInstance<Difference.Same>().forEach { d -> ItemRow(d.type?.let { stringResource(it.look.label) } ?: stringResource(R.string.tools_other_data), RoundedCornerShape(33.dp), subtitle = d.value, tone = Tones.mint, leading = { RowIcon(d.type.icon) }, trailing = { Text(stringResource(R.string.same), style = Type.label) }) }
            ui.records.filterIsInstance<Difference.Changed>().forEach { d -> Pair(stringResource(R.string.x_differs, d.type?.let { stringResource(it.look.label) } ?: stringResource(R.string.tools_other_data)), d.left ?: stringResource(R.string.not_there), d.right ?: stringResource(R.string.not_there)) }
            if (ui.tapsDiffer) Pair(stringResource(R.string.taps_differ), pluralStringResource(R.plurals.taps, ui.left!!.snapshot.taps!!, ui.left.snapshot.taps!!), pluralStringResource(R.plurals.taps, ui.right!!.snapshot.taps!!, ui.right.snapshot.taps!!))
            val pages = ui.pages
            Text((if (pages.isNotEmpty()) pluralStringResource(R.plurals.pages_differ, pages.size, pages.size) + " " else "") + stringResource(R.string.serial_left_out), Modifier.padding(6.dp), style = Type.body, color = Tagalong.colors.onSurfaceVariant)
        } else Text(stringResource(R.string.compare_text), Modifier.padding(6.dp), style = Type.body, color = Tagalong.colors.onSurfaceVariant)
    }
    picking?.let { r -> TagPicker(ui.tags, { picking = null }, { picking = null; onScan(r) }) { picking = null; onPick(it, r) } }
}

@Composable
private fun Pair(title: String, left: String, right: String) {
    Text(title, Modifier.padding(start = 4.dp, top = 6.dp), style = Type.label, color = Tagalong.colors.onSurfaceVariant)
    Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(4.dp)) {
        listOf(Triple(left, Tones.yellow, RoundedCornerShape(26.dp, 8.dp, 8.dp, 26.dp)), Triple(right, Tones.pink, RoundedCornerShape(8.dp, 26.dp, 26.dp, 8.dp))).forEach { (text, tone, shape) ->
            Box(Modifier.weight(1f).fillMaxHeight().background(tone.container, shape).padding(16.dp, 12.dp)) { Text(text, style = Type.item, color = tone.content) }
        }
    }
}
