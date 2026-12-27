package dev.xkaper.tagalong.feature.write

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.xkaper.tagalong.core.data.*
import dev.xkaper.tagalong.core.designsystem.*
import dev.xkaper.tagalong.core.designsystem.R as D
import dev.xkaper.tagalong.core.ndef.*
import dev.xkaper.tagalong.core.nfc.*
import dev.xkaper.tagalong.core.tasks.TaskDef
import dev.xkaper.tagalong.core.tasks.TaskJson
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ComposeUi(
    val build: Build = Build(), val problems: Set<FieldId> = emptySet(), val allGood: Boolean = false, val bytes: Int = 0,
    /** Smallest NTAG that holds it, with its size. Null when it is too large for all of them. */
    val fits: Pair<String, Int>? = null, val tasks: List<TaskDef> = emptyList(), val saved: Boolean = false,
) { val current get() = build.drafts.getOrNull(build.selected) }

/** Real encoded size, wrapper and terminator included. Records with mistakes do not count yet. */
fun composeUi(build: Build, tasks: List<TaskDef>, saved: Boolean = false): ComposeUi {
    val problems = build.drafts.map(RecordCodec::problems)
    val records = build.drafts.filterIndexed { i, _ -> problems[i].isEmpty() }.map(RecordCodec::encode)
    val bytes = if (records.isEmpty()) 0 else TagSize.usedBytes(records)
    return ComposeUi(build, problems.getOrElse(build.selected) { emptySet() }, build.drafts.isNotEmpty() && problems.all { it.isEmpty() }, bytes, TagSize.smallestNtag(bytes), tasks, saved)
}

@HiltViewModel
class ComposeViewModel @Inject constructor(private val desk: ScanDesk, private val library: Library, private val bench: TagWorkbench) : ViewModel() {
    private val saved = MutableStateFlow(false)
    val ui: StateFlow<ComposeUi> = combine(desk.build, library.tasks, saved, ::composeUi).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), composeUi(desk.build.value, emptyList()))

    fun add(type: RecordType) = desk.edit { b -> b.copy(drafts = b.drafts + Draft.blank(type), selected = b.drafts.size) }
    fun select(i: Int) = desk.edit { it.copy(selected = i) }
    fun change(draft: Draft) { saved.value = false; desk.edit { b -> b.copy(drafts = b.drafts.mapIndexed { i, d -> if (i == b.selected) draft else d }) } }
    fun remove() = desk.edit { b -> b.copy(drafts = b.drafts.filterIndexed { i, _ -> i != b.selected }, selected = (b.selected - 1).coerceAtLeast(0)) }
    fun move(by: Int) = desk.edit { b ->
        val to = b.selected + by
        if (to !in b.drafts.indices) b else b.copy(drafts = b.drafts.toMutableList().also { it.add(to, it.removeAt(b.selected)) }, selected = to)
    }
    fun check(on: Boolean) = desk.edit { it.copy(check = on) }
    fun lock(on: Boolean) = desk.edit { it.copy(lock = on) }
    fun clear() = desk.edit { Build() }
    fun saveCard(title: String) = viewModelScope.launch {
        val records = desk.build.value.drafts.filter { RecordCodec.problems(it).isEmpty() }.map(RecordCodec::encode)
        library.saveCard(null, title.ifBlank { mainRecord(records)?.second.orEmpty() }, mainRecord(records)?.second.orEmpty(), records); saved.value = true
    }

    fun write() {
        val b = desk.build.value
        val records = b.drafts.map(RecordCodec::encode)
        bench.start(TagJob(JobKind.Write, writes = true, recordCount = records.size) { ops, session ->
            val uid = session.identity.uid
            val password = desk.passwordFor(uid)
            val done = ops.write(records, WriteOptions(b.check, b.lock, password))
            desk.note(HistoryAction.Write, ops, uid, password)
            WriteReport(records.size, done.bytes, done.checked, b.lock)
        })
    }
}

@Composable
fun ComposeRoute(add: RecordType?, vm: ComposeViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    var added by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(add) { if (add != null && !added) { added = true; vm.add(add) } }
    ComposeScreen(
        ui, { nav.back() }, vm::add, vm::select, vm::change, vm::remove, vm::move, vm::check, vm::lock, { vm.write(); nav.open(Route.Touch) }, { nav.open(Route.WriteMany) },
        { nav.open(Route.Qr()) }, { nav.open(Route.QrCamera) }, { vm.saveCard(it) }, vm::clear, { nav.open(Route.TaskBuilder()) },
    )
}

@Composable
fun ComposeScreen(
    ui: ComposeUi, onBack: () -> Unit = {}, onAdd: (RecordType) -> Unit = {}, onSelect: (Int) -> Unit = {}, onChange: (Draft) -> Unit = {}, onRemove: () -> Unit = {}, onMove: (Int) -> Unit = {},
    onCheck: (Boolean) -> Unit = {}, onLock: (Boolean) -> Unit = {}, onWrite: () -> Unit = {}, onMany: () -> Unit = {}, onQr: () -> Unit = {}, onCamera: () -> Unit = {}, onSave: (String) -> Unit = {}, onClear: () -> Unit = {}, onNewTask: () -> Unit = {},
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var preview by rememberSaveable { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var showProblems by rememberSaveable { mutableStateOf(false) }
    val b = ui.build
    val write = { if (ui.allGood) onWrite() else { showProblems = true; b.drafts.indexOfFirst { RecordCodec.problems(it).isNotEmpty() }.takeIf { it >= 0 }?.let(onSelect); Unit } }
    ToolScreen(
        stringResource(R.string.build_your_tag), onBack, spacing = 12.dp,
        actions = {
            RoundButton(D.drawable.ic_visibility, stringResource(R.string.preview), { preview = true }, enabled = b.drafts.isNotEmpty())
            RoundButton(if (ui.saved) D.drawable.ic_check else D.drawable.ic_save, stringResource(if (ui.saved) R.string.saved_card else R.string.save_as_card), { naming = true }, enabled = ui.allGood)
        },
        bottomBackground = Tagalong.colors.surfaceContainer,
        bottom = {
            Column(Modifier.padding(horizontal = 4.dp)) {
                FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text(androidx.compose.ui.res.pluralStringResource(D.plurals.bytes, ui.bytes, ui.bytes), style = Type.item)
                    Text(if (ui.fits != null) stringResource(R.string.needs_ntag, ui.fits.first) else stringResource(R.string.too_large), style = Type.label, color = if (ui.fits != null) Tagalong.colors.onSurfaceVariant else Tagalong.colors.error)
                }
                WavyBar(ui.bytes / (ui.fits?.second ?: ui.bytes.coerceAtLeast(1)).toFloat(), Modifier.padding(top = 6.dp), color = if (ui.fits != null) Tagalong.colors.primary else Tagalong.colors.error)
            }
            if (b.lock) HoldButton(stringResource(R.string.hold_to_write_lock), stringResource(R.string.write_lock_title), stringResource(R.string.write_lock_text), stringResource(R.string.write_lock_confirm), write, icon = D.drawable.ic_lock, enabled = b.drafts.isNotEmpty())
            else Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(3.dp)) {
                val split = Tones.primary
                androidx.compose.material3.Surface(write, Modifier.weight(1f).semantics { }, enabled = b.drafts.isNotEmpty(), shape = RoundedCornerShape(topStart = 36.dp, bottomStart = 36.dp, topEnd = 8.dp, bottomEnd = 8.dp), color = if (b.drafts.isNotEmpty()) split.container else Tagalong.colors.surfaceContainerHigh, contentColor = if (b.drafts.isNotEmpty()) split.content else Tagalong.colors.onSurfaceVariant) {
                    Row(Modifier.heightIn(min = 66.dp).padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.Center, Alignment.CenterVertically) {
                        Symbol(D.drawable.ic_contactless, Modifier.size(24.dp)); Spacer(Modifier.width(10.dp)); Text(stringResource(R.string.write_write_to_tag), style = Type.button)
                    }
                }
                var menu by remember { mutableStateOf(false) }
                val more = stringResource(R.string.more_ways)
                Box {
                    androidx.compose.material3.Surface({ menu = true }, Modifier.fillMaxHeight().semantics { contentDescription = more }, enabled = ui.allGood, shape = RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp, topEnd = 36.dp, bottomEnd = 36.dp), color = if (ui.allGood) split.container else Tagalong.colors.surfaceContainerHigh, contentColor = if (ui.allGood) split.content else Tagalong.colors.onSurfaceVariant) {
                        Box(Modifier.width(68.dp).fillMaxHeight(), Alignment.Center) { Symbol(D.drawable.ic_keyboard_arrow_down, Modifier.size(26.dp)) }
                    }
                    DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(20.dp), containerColor = Tagalong.extra.row) {
                        DropdownMenuItem({ Text(stringResource(R.string.write_write_many), style = Type.label) }, { menu = false; onMany() }, leadingIcon = { Symbol(D.drawable.ic_layers) })
                        DropdownMenuItem({ Text(stringResource(R.string.write_show_qr), style = Type.label) }, { menu = false; onQr() }, leadingIcon = { Symbol(D.drawable.ic_qr_code_2) })
                    }
                }
            }
        },
    ) {
        RecordChips(b, onSelect) { adding = true }
        val draft = ui.current
        if (draft == null) EmptyState(D.drawable.ic_add, stringResource(R.string.nothing_yet), stringResource(R.string.nothing_yet_text), form = Form.Featured, tone = Tones.pink) { PillButton(stringResource(R.string.add_record), { adding = true }, icon = D.drawable.ic_add, tone = Tones.primary) }
        else {
            DraftForm(draft, ui.problems, onChange, showProblems = showProblems) { field ->
                when (field) {
                    FieldId.TaskJson -> { TaskChoice(ui.tasks, draft[field], { onChange(draft.with(field, it)) }, onNewTask, showProblems && field in ui.problems); true }
                    FieldId.Content -> { BigButton(stringResource(R.string.scan_code), onCamera, Modifier.fillMaxWidth(), D.drawable.ic_qr_code_2, Tones.mint); false }
                    else -> false
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (b.selected > 0) PillButton(stringResource(R.string.move_earlier), { onMove(-1) }, icon = D.drawable.ic_arrow_back)
                if (b.selected < b.drafts.lastIndex) PillButton(stringResource(R.string.move_later), { onMove(1) }, icon = D.drawable.ic_arrow_forward)
                PillButton(stringResource(R.string.remove_record), onRemove, icon = D.drawable.ic_delete)
            }
            SectionTitle(stringResource(R.string.after_writing), Modifier.padding(start = 4.dp, top = 6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SwitchRow(stringResource(R.string.check_it), b.check, onCheck, segmentShape(0, 2), subtitle = stringResource(R.string.check_it_text), icon = D.drawable.ic_verified)
                SwitchRow(stringResource(R.string.write_lock_it), b.lock, onLock, segmentShape(1, 2), subtitle = stringResource(R.string.lock_it_text), icon = D.drawable.ic_lock)
            }
            if (b.drafts.size > 1) PillButton(stringResource(R.string.write_start_over), onClear, icon = D.drawable.ic_restart_alt)
        }
    }
    if (adding) Sheet({ adding = false }, stringResource(R.string.add_record)) {
        Segments(RecordType.entries) { t, shape -> ItemRow(stringResource(t.look.label), shape, subtitle = stringResource(t.look.hint), onClick = { adding = false; onAdd(t) }, leading = { Badge(t.form, t.icon, t.tone()) }) }
    }
    if (preview) Sheet({ preview = false }, stringResource(R.string.preview)) {
        Text(stringResource(R.string.preview_text), style = Type.body, color = Tagalong.colors.onSurfaceVariant)
        Segments(b.drafts) { d, shape ->
            val good = RecordCodec.problems(d).isEmpty()
            ItemRow(stringResource(d.type.look.label), shape, subtitle = if (good) RecordCodec.summary(d) else stringResource(R.string.write_not_finished), leading = { Badge(d.type.form, d.type.icon, d.type.tone()) },
                trailing = { if (good) Text(stringResource(R.string.write_size_b, RecordCodec.encode(d).encodedSize), style = Type.label, color = Tagalong.colors.onSurfaceVariant) else Symbol(D.drawable.ic_warning, label = stringResource(R.string.write_not_finished)) })
        }
    }
    if (naming) {
        var name by rememberSaveable { mutableStateOf("") }
        ConfirmDialog(stringResource(R.string.save_as_card), stringResource(R.string.save_as_card_text), stringResource(D.string.save), { naming = false; onSave(name) }, { naming = false }) { Field(stringResource(R.string.card_name), name, { name = it }) }
    }
}

@Composable
private fun RecordChips(b: Build, onSelect: (Int) -> Unit, onAdd: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) {
            b.drafts.forEachIndexed { i, d ->
                val on = i == b.selected
                val label = stringResource(d.type.look.label)
                val tone = d.type.tone()
                val haptics = LocalHaptics.current
                Row(
                    Modifier.clip(CircleShape).background(if (on) tone.container else Tagalong.colors.surfaceContainerHigh).selectable(on, role = Role.Tab) { if (!on) haptics.tick(); onSelect(i) }.semantics { contentDescription = label }
                        .heightIn(min = 56.dp).padding(start = 8.dp, end = if (on) 18.dp else 8.dp),
                    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
                ) {
                    Badge(d.type.form, d.type.icon, if (on) Tone(tone.content, tone.container) else tone, size = 40.dp, iconSize = 21.dp)
                    if (on) Text(label, style = Type.item, color = tone.content)
                }
            }
        }
        SideButton(D.drawable.ic_add, stringResource(R.string.add_record), onAdd, tone = Tones.primary, size = 56.dp)
    }
}

@Composable
private fun TaskChoice(tasks: List<TaskDef>, json: String, onPick: (String) -> Unit, onNew: () -> Unit, problem: Boolean) {
    val chosen = TaskJson.decode(json)
    if (tasks.isEmpty()) Note(stringResource(R.string.write_no_tasks)) { PillButton(stringResource(R.string.make_task), onNew, Modifier.padding(top = 10.dp), D.drawable.ic_bolt, Tones.primary) }
    else Segments(tasks) { t, shape -> ItemRow(t.name, shape, onClick = { onPick(TaskJson.encode(t)) }, leading = { Badge(Form.Expert, D.drawable.ic_bolt, Tones.green) }, trailing = { if (chosen?.id == t.id) Symbol(D.drawable.ic_check, label = stringResource(R.string.chosen)) }) }
    if (problem) Text(stringResource(D.string.problem_missing), style = Type.small, color = Tagalong.colors.error)
}
