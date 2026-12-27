package dev.xkaper.tagalong.feature.tag

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.xkaper.tagalong.core.chips.*
import dev.xkaper.tagalong.core.data.*
import dev.xkaper.tagalong.core.data.Library
import dev.xkaper.tagalong.core.designsystem.*
import dev.xkaper.tagalong.core.designsystem.R as D
import dev.xkaper.tagalong.core.ndef.*
import dev.xkaper.tagalong.core.nfc.*
import dev.xkaper.tagalong.core.tasks.TaskJson
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TagUi(val tag: CurrentTag? = null, val missing: Boolean = false, val groups: List<TagGroup> = emptyList(), val sending: Boolean = false, val result: Pair<RecordAction, OpenResult>? = null)

@HiltViewModel
class TagViewModel @Inject constructor(private val desk: ScanDesk, private val library: Library, private val bench: TagWorkbench, private val opener: RecordOpener) : ViewModel() {
    private val extra = MutableStateFlow(TagUi())
    val ui: StateFlow<TagUi> = combine(desk.current, library.groups, extra) { t, g, e -> e.copy(tag = t, groups = g) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TagUi(desk.current.value))

    /** Shows a saved tag or an old scan. With neither, the tag at hand stays. */
    fun open(savedId: Long?, historyId: Long?) { viewModelScope.launch {
        if (savedId != null) library.load(savedId)?.let { desk.show(it, library.tag(savedId)?.name.orEmpty(), savedId) } ?: extra.update { it.copy(missing = true) }
        else if (historyId != null) library.loadHistory(historyId)?.let { s -> library.tagFor(s.uid).let { desk.show(s, it?.name ?: mainRecord(s.records)?.second?.take(60).orEmpty(), it?.id) } } ?: extra.update { it.copy(missing = true) }
        else if (desk.current.value == null) extra.update { it.copy(missing = true) }
    } }

    fun save(name: String, group: Long?) { viewModelScope.launch {
        val t = desk.current.value ?: return@launch
        val id = library.save(t.snapshot, name.trim().ifEmpty { null }, group)
        desk.show(t.snapshot, library.tag(id)?.name ?: name, id)
    } }
    fun rename(name: String) { viewModelScope.launch { val id = desk.current.value?.savedId ?: return@launch; library.rename(id, name); desk.rename(name.trim()) } }
    fun move(group: Long?) { viewModelScope.launch { desk.current.value?.savedId?.let { library.move(it, group) } } }
    fun delete() { viewModelScope.launch { val t = desk.current.value ?: return@launch; t.savedId?.let { library.delete(it) }; desk.show(t.snapshot, t.name, null) } }

    fun edit() { desk.current.value?.snapshot?.let { s -> desk.edit { Build(s.records.mapNotNull(RecordCodec::decode), editingUid = s.uidText) } } }
    fun readWith(password: String) { desk.typedPassword = TagPassword.parse(password) ?: return; bench.start(desk.readJob()) }
    fun readAgain() = bench.start(desk.readJob())

    fun act(draft: Draft, record: NdefRecord) { viewModelScope.launch {
        extra.update { it.copy(sending = true, result = null) }
        val r = opener.open(draft, record)
        extra.update { it.copy(sending = false, result = actionFor(draft, record) to r) }
    } }
    fun clearResult() = extra.update { it.copy(result = null) }
}

@Composable
fun TagRoute(savedId: Long?, historyId: Long?, vm: TagViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    LaunchedEffect(savedId, historyId) { vm.open(savedId, historyId) }
    TagScreen(
        ui, { nav.back() }, nav::open, vm::save, vm::rename, vm::move, { vm.delete(); nav.back() }, { vm.edit(); nav.open(Route.Compose()) },
        { vm.readWith(it); nav.open(Route.Touch) }, { vm.readAgain(); nav.open(Route.Touch) }, vm::act, vm::clearResult,
    )
}

@Composable
fun accessText(a: Access) = stringResource(when (a) {
    Access.Open -> D.string.access_open; Access.ReadOnly -> D.string.access_read_only; Access.PartlyLocked -> D.string.access_partly
    Access.PasswordToWrite -> D.string.access_password_write; Access.PasswordToRead -> D.string.access_password_read; Access.Unknown -> D.string.access_unknown
})

@Composable
fun chipText(chip: ChipModel) = if (chip == ChipModel.Unknown) stringResource(R.string.unknown_chip) else chip.maker?.let { stringResource(R.string.chip_by, chip.label, it) } ?: chip.label

@Composable
private fun standardText(s: Standard) = stringResource(when (s) {
    Standard.Type2A -> R.string.std_type2; Standard.ClassicA -> R.string.std_classic; Standard.Type4 -> R.string.std_type4; Standard.Type5V -> R.string.std_type5
    Standard.Type3F -> R.string.std_type3; Standard.TypeB -> R.string.std_b; Standard.Unknown -> D.string.access_unknown
})

@Composable
fun TagScreen(
    ui: TagUi, onBack: () -> Unit = {}, onOpen: (Route) -> Unit = {}, onSave: (String, Long?) -> Unit = { _, _ -> }, onRename: (String) -> Unit = {}, onMove: (Long?) -> Unit = {}, onDelete: () -> Unit = {}, onEdit: () -> Unit = {},
    onPassword: (String) -> Unit = {}, onReadAgain: () -> Unit = {}, onAct: (Draft, NdefRecord) -> Unit = { _, _ -> }, onClearResult: () -> Unit = {},
) {
    val tag = ui.tag
    if (tag == null) { ToolScreen(stringResource(R.string.tag), onBack) { if (ui.missing) EmptyState(D.drawable.ic_nfc, stringResource(R.string.tag_no_tag), stringResource(R.string.no_tag_text)) }; return }
    val s = tag.snapshot
    var detail by rememberSaveable(s.uidText) { mutableStateOf<Int?>(null) }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    val pane = LocalInPane.current
    val context = LocalContext.current
    val shareTitle = stringResource(D.string.share)
    val labels = s.records.map { r -> RecordCodec.decode(r)?.let { stringResource(it.type.look.label) to RecordCodec.summary(it) } }
    val share = {
        val text = (listOf(tag.name).filter { it.isNotBlank() } + labels.filterNotNull().map { (l, t) -> "$l: $t" }).joinToString("\n")
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), shareTitle)); Unit
    }
    val hero = mainRecord(s.records)?.first.hero()
    Box(Modifier.fillMaxSize().background(if (pane) Tagalong.colors.surfaceContainer else Tagalong.colors.surface)) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                Hero(tag, hero, if (pane) null else onBack, s.records.any { RecordCodec.decode(it) != null }, share, buildList {
                    if (tag.savedId == null) add(MenuEntry(stringResource(R.string.save_to_library), D.drawable.ic_save) { dialog = "save" })
                    else {
                        add(MenuEntry(stringResource(R.string.tag_rename), D.drawable.ic_edit) { dialog = "rename" })
                        add(MenuEntry(stringResource(R.string.move), D.drawable.ic_folder) { dialog = "move" })
                    }
                    if (s.records.isNotEmpty()) add(MenuEntry(stringResource(R.string.tag_show_qr), D.drawable.ic_qr_code_2) { onOpen(Route.Qr()) })
                    if (s.dump != null) add(MenuEntry(stringResource(R.string.save_dump), D.drawable.ic_download) { onOpen(Route.SaveDump) })
                    add(MenuEntry(stringResource(R.string.compare), D.drawable.ic_compare_arrows) { onOpen(Route.Compare) })
                    if (tag.savedId != null) add(MenuEntry(stringResource(D.string.delete), D.drawable.ic_delete, danger = true) { dialog = "delete" })
                })
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp), Arrangement.spacedBy(12.dp)) {
                    Problems(s, onPassword, onReadAgain)
                    if (s.records.isEmpty() && s.blank && !s.unreadableContent && s.access != Access.PasswordToRead && s.chip != ChipModel.Unknown && s.capacity != null)
                        EmptyState(D.drawable.ic_edit_square, stringResource(R.string.tag_blank), stringResource(R.string.blank_text), form = Form.Featured, tone = Tones.pink) { PillButton(stringResource(R.string.fill_it), onEdit, icon = D.drawable.ic_add, tone = Tones.primary) }
                    if (s.records.isNotEmpty()) {
                        SectionTitle(pluralStringResource(D.plurals.records, s.records.size, s.records.size), Modifier.padding(horizontal = 4.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            s.records.forEachIndexed { i, r ->
                                val d = RecordCodec.decode(r)
                                ItemRow(
                                    labels[i]?.first ?: stringResource(R.string.tag_other_data), segmentShape(i, s.records.size), subtitle = labels[i]?.second ?: r.typeName, onClick = { onClearResult(); detail = i },
                                    leading = { Badge(d?.type.form, d?.type.icon, d?.type.tone(), size = 50.dp) }, trailing = { Text(stringResource(R.string.tag_size_b, r.encodedSize), style = Type.small, color = Tagalong.colors.onSurfaceVariant) },
                                )
                            }
                        }
                    }
                    Facts(listOfNotNull(
                        stringResource(R.string.tag_serial) to s.uidText, stringResource(R.string.standard) to standardText(s.standard), stringResource(R.string.tag_writing) to accessText(s.access),
                        s.taps?.let { stringResource(R.string.taps) to "%,d".format(it) } ?: if (s.chip.hasTapCounter) stringResource(R.string.taps) to stringResource(R.string.taps_off) else null,
                    ))
                }
            }
            Actions(s, pane, onOpen, onEdit)
        }
    }
    detail?.let { i -> s.records.getOrNull(i)?.let { r -> RecordSheet(r, ui, { detail = null; onClearResult() }, onAct, { detail = null; onOpen(Route.RunTask(it)) }) } }
    when (dialog) {
        "save" -> NameDialog(stringResource(R.string.save_to_library), tag.name, ui.groups, { n, g -> dialog = null; onSave(n, g) }) { dialog = null }
        "rename" -> NameDialog(stringResource(R.string.tag_rename), tag.name, null, { n, _ -> dialog = null; onRename(n) }) { dialog = null }
        "move" -> Sheet({ dialog = null }, stringResource(R.string.move)) {
            Segments(listOf<TagGroup?>(null) + ui.groups) { g, shape -> ItemRow(g?.name ?: stringResource(R.string.no_group), shape, onClick = { dialog = null; onMove(g?.id) }, leading = { RowIcon(D.drawable.ic_folder) }) }
            if (ui.groups.isEmpty()) Text(stringResource(R.string.no_groups), style = Type.small, color = Tagalong.colors.onSurfaceVariant)
        }
        "delete" -> ConfirmDialog(stringResource(R.string.tag_delete_title), stringResource(R.string.tag_delete_text), stringResource(D.string.delete), { dialog = null; onDelete() }, { dialog = null }, danger = true)
    }
}

@Composable
private fun Hero(tag: CurrentTag, hero: HeroColors, onBack: (() -> Unit)?, canShare: Boolean, onShare: () -> Unit, menu: List<MenuEntry>) {
    val s = tag.snapshot
    val button = Tone(hero.button, hero.tone.content)
    CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides hero.tone.content) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 48.dp, bottomEnd = 48.dp)).background(hero.tone.container), Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 640.dp).fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                FormBox(Form.Featured, hero.shape, Modifier.align(Alignment.TopEnd).offset(x = 28.dp, y = 62.dp).size(176.dp)) { Symbol(mainRecord(s.records)?.first.icon, Modifier.size(96.dp).offset(x = (-4).dp)) }
                Column(Modifier.fillMaxWidth().padding(16.dp, 8.dp, 16.dp, 26.dp)) {
                    TopRow(onBack, tone = button) {
                        if (canShare) RoundButton(D.drawable.ic_share, stringResource(D.string.share), onShare, tone = button)
                        MoreMenu(menu, button)
                    }
                    Spacer(Modifier.height(12.dp))
                    Column(Modifier.padding(horizontal = 4.dp)) {
                        val name = tag.name.ifBlank { stringResource(if (s.records.isEmpty()) R.string.tag_blank_tag else R.string.tag_a_tag) }
                        Headline(name, Modifier.fillMaxWidth(0.66f).heightIn(min = 118.dp).wrapContentHeight(Alignment.Bottom), 42.sp, hero.tone.content, maxLines = 4)
                        Text(chipText(s.chip), Modifier.padding(top = 8.dp), style = Type.label)
                        val room = s.capacity
                        if (room != null && room > 0) {
                            FlowRow(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.SpaceBetween) {
                                Text(stringResource(R.string.used_of, s.usedBytes, room), style = Type.label); Text(stringResource(R.string.free, s.free ?: 0), style = Type.label)
                            }
                            WavyBar((s.usedBytes.toFloat() / room).coerceIn(0f, 1f), Modifier.padding(top = 6.dp), hero.tone.content, hero.track)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Problems(s: TagSnapshot, onPassword: (String) -> Unit, onReadAgain: () -> Unit) {
    if (s.access == Access.PasswordToRead) {
        var typed by rememberSaveable(s.uidText) { mutableStateOf("") }
        Note(stringResource(R.string.hidden_text), title = stringResource(R.string.hidden), tone = Tones.pink) {
            Field(stringResource(R.string.tag_password), typed, { typed = it.take(8) }, Modifier.padding(top = 10.dp), secret = true)
            BigButton(stringResource(R.string.read_with_password), { onPassword(typed) }, Modifier.fillMaxWidth().padding(top = 8.dp), D.drawable.ic_password, enabled = TagPassword.parse(typed) != null, minHeight = 56.dp)
        }
    }
    if (s.unreadableContent) Note(stringResource(R.string.broken_text), title = stringResource(R.string.broken), tone = Tones.dangerSoft)
    if (s.chip == ChipModel.Unknown || (s.capacity == null && s.records.isEmpty())) Note(stringResource(if (s.chip.family == ChipFamily.Classic) R.string.classic_text else R.string.unsupported_text), title = stringResource(R.string.unsupported), tone = Tones.yellow)
    if (s.access == Access.ReadOnly) Note(stringResource(R.string.locked_text), title = stringResource(R.string.locked))
}

/** Two by two, one per row when text is large. */
@Composable
private fun Facts(facts: List<Pair<String, String>>) {
    val columns = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f) 1 else 2
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        facts.chunked(columns).forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, value) ->
                    Column(Modifier.weight(1f).fillMaxHeight().background(Tagalong.extra.row, RoundedCornerShape(26.dp)).semantics(mergeDescendants = true) {}.padding(16.dp, 13.dp)) {
                        Text(label, style = Type.small, color = Tagalong.colors.onSurfaceVariant)
                        FitText(value, Type.item, color = Tagalong.colors.onSurface, maxLines = 2)
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Actions(s: TagSnapshot, pane: Boolean, onOpen: (Route) -> Unit, onEdit: () -> Unit) {
    val insets = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
    if (pane) FlowRow(Modifier.fillMaxWidth().then(insets).padding(16.dp, 8.dp, 16.dp, 16.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        BigButton(stringResource(D.string.edit), onEdit, icon = D.drawable.ic_edit)
        BigButton(stringResource(R.string.copy), { onOpen(Route.Copy) }, icon = D.drawable.ic_content_copy, tone = Tones.mint)
        if (s.dump != null) BigButton(stringResource(R.string.memory), { onOpen(Route.Memory) }, icon = D.drawable.ic_memory, tone = Tones.mint)
        BigButton(stringResource(R.string.protect), { onOpen(Route.Protect()) }, icon = D.drawable.ic_lock, tone = Tones.mint)
    }
    else Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().then(insets).padding(16.dp, 8.dp, 16.dp, 14.dp), Arrangement.spacedBy(8.dp)) {
        val t = Tones.mint
        CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides t.content) {
            Row(Modifier.weight(1f).height(66.dp).background(t.container, CircleShape).padding(horizontal = 10.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                PlainIconButton(D.drawable.ic_content_copy, stringResource(R.string.copy), { onOpen(Route.Copy) })
                PlainIconButton(D.drawable.ic_memory, stringResource(R.string.memory), { onOpen(Route.Memory) }, enabled = s.dump != null)
                PlainIconButton(D.drawable.ic_lock, stringResource(R.string.protect), { onOpen(Route.Protect()) })
                PlainIconButton(D.drawable.ic_ink_eraser, stringResource(R.string.erase), { onOpen(Route.Erase()) })
            }
        }
        SideButton(D.drawable.ic_edit, stringResource(R.string.edit_records), onEdit, tone = Tones.primary)
    }
}

/** Everything a record holds, before anything can be opened. Passwords stay hidden until asked for. */
@Composable
private fun RecordSheet(record: NdefRecord, ui: TagUi, onClose: () -> Unit, onAct: (Draft, NdefRecord) -> Unit, onRun: (String) -> Unit) {
    val draft = RecordCodec.decode(record)
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val shareTitle = stringResource(D.string.share)
    var secret by remember { mutableStateOf(true) }
    val uri = UriRecord.decode(record)
    val action = actionFor(draft, record)
    Sheet(onClose, draft?.let { stringResource(it.type.look.label) } ?: stringResource(R.string.tag_other_data)) {
        val task = draft?.takeIf { it.type == RecordType.Task }?.let { TaskJson.decode(it[FieldId.TaskJson]) }
        val rows = when {
            draft == null -> listOf(stringResource(R.string.type) to record.typeName, stringResource(R.string.bytes_label) to record.payload.toHex(" ").uppercase().take(1500))
            uri != null -> listOf(stringResource(R.string.full_address) to uri)
            task != null -> listOf(stringResource(D.string.field_name) to task.name, stringResource(R.string.steps) to task.steps.size.toString())
            else -> draft.type.fields.filter { draft[it.id].isNotBlank() }.map { stringResource(it.id.label) to if (it.kind == FieldKind.Password && secret) "••••••••" else draft[it.id] }
        }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            rows.forEachIndexed { i, (label, value) ->
                Column(Modifier.fillMaxWidth().background(Tagalong.extra.row, segmentShape(i, rows.size)).padding(16.dp, 11.dp)) {
                    Text(label, style = Type.small, color = Tagalong.colors.onSurfaceVariant)
                    SelectionContainer { Text(value, style = if (draft == null) Type.code else Type.item) }
                }
            }
        }
        val hasSecret = draft?.type == RecordType.Wifi && draft[FieldId.Password].isNotEmpty()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val text = uri ?: if (task != null) task.name else rows.filterNot { hasSecret && it.second.startsWith("•") }.joinToString("\n") { (l, v) -> if (rows.size == 1) v else "$l: $v" }
            if (hasSecret) PillButton(stringResource(if (secret) R.string.show_password else R.string.hide_password), { secret = !secret }, icon = if (secret) D.drawable.ic_visibility else D.drawable.ic_visibility_off)
            PillButton(stringResource(R.string.copy_text), { clipboard.setText(AnnotatedString(text)) }, icon = D.drawable.ic_content_copy)
            PillButton(shareTitle, { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), shareTitle)) }, icon = D.drawable.ic_share)
        }
        when {
            action == RecordAction.Send -> Note(stringResource(R.string.webhook_ask, draft!![FieldId.Method].ifEmpty { "POST" }, draft[FieldId.Url]), title = stringResource(R.string.webhook_ask_title))
            action == RecordAction.Pair -> Note(stringResource(R.string.pair_text))
            action == RecordAction.None && uri != null -> Note(stringResource(R.string.blocked_address), tone = Tones.dangerSoft)
            action == RecordAction.None && draft?.type == RecordType.Webhook -> Note(stringResource(R.string.webhook_blocked), tone = Tones.dangerSoft)
        }
        ui.result?.let { (a, r) -> AnnouncedText(stringResource(when {
            r == OpenResult.NoApp -> R.string.no_app; r == OpenResult.Failed -> if (a == RecordAction.Send) R.string.send_failed else R.string.open_failed
            a == RecordAction.Send -> R.string.sent; a == RecordAction.Join -> R.string.join_asked; else -> R.string.tag_opened
        }), color = if (r == OpenResult.Done) Tagalong.colors.onSurface else Tagalong.colors.error, urgent = r != OpenResult.Done) }
        val (label, icon) = when (action) {
            RecordAction.Open -> R.string.open_this to D.drawable.ic_open_in_new; RecordAction.Join -> R.string.join to D.drawable.ic_wifi; RecordAction.SaveContact -> R.string.save_contact to D.drawable.ic_person
            RecordAction.SaveEvent -> R.string.save_event to D.drawable.ic_event; RecordAction.OpenApp -> R.string.open_app to D.drawable.ic_apps; RecordAction.Pair -> R.string.open_bluetooth to D.drawable.ic_bluetooth
            RecordAction.Run -> R.string.look_at_task to D.drawable.ic_bolt; RecordAction.Send -> R.string.send_now to D.drawable.ic_send; RecordAction.CallHelp -> R.string.call_contact to D.drawable.ic_call
            RecordAction.None -> return@Sheet
        }
        BigButton(stringResource(label), { if (action == RecordAction.Run) onRun(draft!![FieldId.TaskJson]) else onAct(draft!!, record) }, Modifier.fillMaxWidth(), icon, enabled = !ui.sending)
    }
}

@Composable
private fun NameDialog(title: String, start: String, groups: List<TagGroup>?, onDone: (String, Long?) -> Unit, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(start) }
    var group by rememberSaveable { mutableStateOf<Long?>(null) }
    ConfirmDialog(title, "", stringResource(D.string.save), { onDone(name, group) }, onClose) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(stringResource(D.string.field_name), name, { name = it.take(80) })
            if (!groups.isNullOrEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                groups.forEach { g -> PillButton(g.name, { group = if (group == g.id) null else g.id }, icon = if (group == g.id) D.drawable.ic_check else null, tone = if (group == g.id) Tones.primary else Tones.quiet) }
            }
        }
    }
}
