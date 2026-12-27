package dev.xkaper.tagalong.feature.library

import android.net.Uri
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.xkaper.tagalong.core.chips.Dumps
import dev.xkaper.tagalong.core.data.*
import dev.xkaper.tagalong.core.data.Library
import dev.xkaper.tagalong.core.designsystem.*
import dev.xkaper.tagalong.core.designsystem.R as D
import dev.xkaper.tagalong.core.ndef.RecordType
import dev.xkaper.tagalong.core.nfc.TagWorkbench
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class LibraryUi(
    val tags: List<SavedTag> = emptyList(), val groups: List<TagGroup> = emptyList(), val cards: List<ShareCard> = emptyList(), val history: List<HistoryItem> = emptyList(), val dumps: List<SavedDump> = emptyList(),
    val query: String = "", val group: TagGroup? = null, val message: Int? = null, val loaded: Boolean = true,
) {
    private fun hit(vararg text: String) = query.isBlank() || text.any { it.contains(query.trim(), true) }
    val shownTags get() = tags.filter { (if (query.isNotBlank()) true else if (group != null) it.groupId == group.id else it.groupId == null || groups.none { g -> g.id == it.groupId }) && hit(it.name, it.summary, it.words, it.uid, it.chip.label) }
    val shownGroups get() = if (group != null) emptyList() else groups.filter { hit(it.name) }
    val shownCards get() = cards.filter { hit(it.title, it.subtitle) }
    val shownHistory get() = history.filter { hit(it.name, it.summary, it.uid, it.chip.label) }
    val shownDumps get() = dumps.filter { hit(it.name, it.chip.label) }
}

@HiltViewModel
class LibraryViewModel @Inject constructor(@ApplicationContext private val context: Context, private val library: Library, private val settings: SettingsStore, private val desk: ScanDesk, private val bench: TagWorkbench) : ViewModel() {
    private val view = MutableStateFlow(LibraryUi())
    private val lists = combine(library.tags, library.groups, library.cards, library.history, library.dumps) { t, g, c, h, d -> LibraryUi(t, g, c, h, d) }
    val ui: StateFlow<LibraryUi> = combine(lists, view) { l, v -> l.copy(query = v.query, group = v.group?.let { o -> l.groups.firstOrNull { it.id == o.id } }, message = v.message) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryUi(loaded = false))

    fun search(q: String) = view.update { it.copy(query = q) }
    fun openGroup(g: TagGroup?) = view.update { it.copy(group = g) }
    fun dismissMessage() = view.update { it.copy(message = null) }
    fun addGroup(name: String) { viewModelScope.launch { if (name.isNotBlank()) library.addGroup(name) } }
    fun renameGroup(name: String) { viewModelScope.launch { view.value.group?.let { if (name.isNotBlank()) library.renameGroup(it.id, name) } } }
    fun deleteGroup() { viewModelScope.launch { view.value.group?.let { library.deleteGroup(it.id) }; openGroup(null) } }
    fun deleteHistory(id: Long) { viewModelScope.launch { library.deleteHistory(id) } }
    fun clearHistory() { viewModelScope.launch { library.clearHistory() } }
    fun deleteDump(id: Long) { viewModelScope.launch { library.deleteDump(id) } }
    fun build() = desk.edit { Build() }
    fun scanAndSave() { viewModelScope.launch { settings.update { it.copy(scanMode = ScanMode.ReadAndSave) }; bench.start(desk.readJob()) } }

    fun importDump(uri: Uri) { viewModelScope.launch {
        val ok = withContext(Dispatchers.IO) { runCatching {
            val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readNBytesCompat(2_000_000) }
            val dump = Dumps.import(bytes)
            library.saveDump(uri.lastPathSegment.orEmpty().substringAfterLast('/').substringBeforeLast('.').ifBlank { dump.chip.label }, dump)
        }.isSuccess }
        view.update { it.copy(message = if (ok) R.string.dump_imported else R.string.dump_bad) }
    } }
}

private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream(); val part = ByteArray(16_384)
    while (true) { val n = read(part); if (n < 0) break; out.write(part, 0, n); require(out.size() <= max) }
    return out.toByteArray()
}

@Composable
fun LibraryRoute(vm: LibraryViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importDump) }
    LibraryScreen(
        ui, vm::search, nav::open, vm::openGroup, { vm.scanAndSave(); nav.open(Route.Touch) }, { vm.build(); nav.open(Route.Compose()) }, { pick.launch(arrayOf("*/*")) }, vm::addGroup, vm::renameGroup, vm::deleteGroup,
        vm::deleteHistory, vm::clearHistory, vm::deleteDump, vm::dismissMessage,
    )
}

@Composable
fun LibraryScreen(
    ui: LibraryUi, onSearch: (String) -> Unit = {}, onOpen: (Route) -> Unit = {}, onGroup: (TagGroup?) -> Unit = {}, onScan: () -> Unit = {}, onBuild: () -> Unit = {}, onImport: () -> Unit = {}, onAddGroup: (String) -> Unit = {},
    onRenameGroup: (String) -> Unit = {}, onDeleteGroup: () -> Unit = {}, onDeleteHistory: (Long) -> Unit = {}, onClearHistory: () -> Unit = {}, onDeleteDump: (Long) -> Unit = {}, onMessage: () -> Unit = {}, startTab: Int = 0, startAdding: Boolean = false,
) {
    var tab by rememberSaveable { mutableIntStateOf(startTab) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(startAdding) }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    androidx.activity.compose.BackHandler(adding || ui.group != null) { if (adding) adding = false else onGroup(null) }
    Box(Modifier.fillMaxSize()) {
        Screen(spacing = 10.dp, top = {
            if (ui.group == null) HomeRow {
                RoundButton(if (searching) D.drawable.ic_close else D.drawable.ic_search, stringResource(if (searching) D.string.close else D.string.search), { searching = !searching; onSearch("") })
                RoundButton(D.drawable.ic_settings, stringResource(D.string.settings), { onOpen(Route.Settings) })
            } else TopRow({ onGroup(null) }) { MoreMenu(listOf(MenuEntry(stringResource(R.string.library_rename), D.drawable.ic_edit) { dialog = "rename" }, MenuEntry(stringResource(D.string.delete), D.drawable.ic_delete, danger = true) { dialog = "delete" })) }
        }) {
            Headline(ui.group?.name ?: stringResource(R.string.kept_tags), Modifier.padding(horizontal = 4.dp), 54.sp)
            if (searching) SearchField(ui.query, onSearch, stringResource(R.string.search_library))
            if (ui.group == null) ConnectedButtons(listOf(stringResource(R.string.tags), stringResource(R.string.cards), stringResource(R.string.history)), tab, { tab = it }, icons = listOf(D.drawable.ic_nfc, D.drawable.ic_credit_card, D.drawable.ic_history))
            when (if (ui.group != null) 0 else tab) { 0 -> Tags(ui, onOpen, onGroup, onDeleteDump); 1 -> Cards(ui, onOpen); else -> History(ui, onOpen, onDeleteHistory) { dialog = "clear" } }
            Spacer(Modifier.height(70.dp))
        }
        AddMenu(adding, { adding = it }, listOf(
            Triple(R.string.scan_and_save, D.drawable.ic_contactless, onScan), Triple(R.string.build_a_tag, D.drawable.ic_edit_square, onBuild), Triple(R.string.library_new_card, D.drawable.ic_credit_card) { onOpen(Route.EditCard()) },
            Triple(R.string.import_dump, D.drawable.ic_upload, onImport), Triple(R.string.new_group, D.drawable.ic_folder) { dialog = "group" },
        ))
    }
    when (dialog) {
        "group" -> NameDialog(stringResource(R.string.new_group), "", { dialog = null; onAddGroup(it) }) { dialog = null }
        "rename" -> NameDialog(stringResource(R.string.library_rename), ui.group?.name.orEmpty(), { dialog = null; onRenameGroup(it) }) { dialog = null }
        "delete" -> ConfirmDialog(stringResource(R.string.delete_group), stringResource(R.string.delete_group_text), stringResource(D.string.delete), { dialog = null; onDeleteGroup() }, { dialog = null }, danger = true)
        "clear" -> ConfirmDialog(stringResource(R.string.clear_history), stringResource(R.string.clear_history_text), stringResource(D.string.clear), { dialog = null; onClearHistory() }, { dialog = null }, danger = true)
    }
    ui.message?.let { m -> ConfirmDialog(stringResource(if (m == R.string.dump_imported) R.string.import_done else R.string.import_failed), stringResource(m), stringResource(D.string.ok), onMessage, onMessage, dismiss = "") }
}

@Composable
private fun Tags(ui: LibraryUi, onOpen: (Route) -> Unit, onGroup: (TagGroup?) -> Unit, onDeleteDump: (Long) -> Unit) {
    val tags = ui.shownTags; val groups = ui.shownGroups; val dumps = if (ui.group == null) ui.shownDumps else emptyList()
    if (tags.isEmpty() && groups.isEmpty() && dumps.isEmpty()) {
        if (ui.query.isNotBlank()) NoResults() else if (ui.group != null) EmptyState(D.drawable.ic_folder, stringResource(R.string.empty_group), stringResource(R.string.empty_group_text), form = Form.Inspect)
        else if (ui.loaded) EmptyState(D.drawable.ic_bookmarks, stringResource(R.string.empty_library), stringResource(R.string.empty_library_text), form = Form.Inspect, tone = Tones.pink)
        return
    }
    val all = tags + groups
    Segments(all) { item, shape ->
        if (item is SavedTag) { val open = LocalOpenTag.current?.savedId == item.id; ItemRow(item.name.ifBlank { stringResource(R.string.unnamed) }, if (open) CircleShape else shape, tone = if (open) Tones.yellow else Tones.row, subtitle = listOf(item.chip.label, tagAbout(item)).filter { it.isNotBlank() }.joinToString(", "), onClick = { onOpen(Route.Tag(savedId = item.id)) }, leading = { Badge(item.mainType.form, item.mainType.icon, if (open) Tones.onYellow else item.mainType.tone(), size = 50.dp) }) }
        else if (item is TagGroup) ItemRow(item.name, shape, subtitle = pluralStringResource(R.plurals.tags_in_group, item.count, item.count), onClick = { onGroup(item) }, leading = { Badge(Form.Expert, D.drawable.ic_folder, Tones.mint, size = 50.dp) }, trailing = { Chevron() })
    }
    if (dumps.isNotEmpty()) {
        SectionTitle(stringResource(R.string.dumps), Modifier.padding(start = 4.dp, top = 8.dp))
        Segments(dumps) { d, shape -> ItemRow(d.name, shape, subtitle = listOf(d.chip.label, dayText(d.savedAt)).joinToString(", "), onClick = { onOpen(Route.Restore) }, onClickLabel = stringResource(R.string.library_restore), leading = { Badge(Form.Inspect, D.drawable.ic_memory, Tones.yellow, size = 50.dp) }, trailing = { PlainIconButton(D.drawable.ic_delete, stringResource(R.string.delete_named, d.name), { onDeleteDump(d.id) }) }) }
    }
}

@Composable
private fun tagAbout(t: SavedTag): String = when {
    t.mainType == RecordType.Task -> stringResource(R.string.runs, t.summary)
    t.mainType == null -> stringResource(R.string.library_blank)
    t.summary.isNotBlank() && t.summary != t.name -> t.summary.take(60)
    else -> stringResource(t.mainType!!.look.label).lowercase()
}

@Composable
private fun Cards(ui: LibraryUi, onOpen: (Route) -> Unit) {
    if (ui.shownCards.isEmpty()) { if (ui.query.isNotBlank()) NoResults() else EmptyState(D.drawable.ic_credit_card, stringResource(R.string.no_cards), stringResource(R.string.no_cards_text), form = Form.Featured, tone = Tones.pink); return }
    Segments(ui.shownCards) { c, shape -> ItemRow(c.title, shape, subtitle = c.subtitle.ifBlank { null }, onClick = { onOpen(Route.EditCard(c.id)) }, leading = { Badge(c.mainType.form, c.mainType.icon, c.mainType.tone(), size = 50.dp) }, trailing = { Chevron() }) }
    BigButton(stringResource(R.string.library_be_the_tag), { onOpen(Route.Card) }, Modifier.fillMaxWidth(), D.drawable.ic_contactless, Tones.mint)
}

@Composable
private fun History(ui: LibraryUi, onOpen: (Route) -> Unit, onDelete: (Long) -> Unit, onClear: () -> Unit) {
    val list = ui.shownHistory
    if (list.isEmpty()) { if (ui.query.isNotBlank()) NoResults() else EmptyState(D.drawable.ic_history, stringResource(R.string.no_history), stringResource(R.string.no_history_text), form = Form.Inspect); return }
    list.take(300).groupBy { dayText(it.at) }.forEach { (day, items) ->
        SectionTitle(day.replaceFirstChar(Char::uppercase), Modifier.padding(start = 4.dp, top = 6.dp))
        Segments(items) { h, shape ->
            val name = h.name.ifBlank { h.summary.take(60) }.ifBlank { stringResource(R.string.library_blank_tag) }
            ItemRow(name, shape, subtitle = stringResource(R.string.action_at, stringResource(h.action.title), h.chip.label, Dates.time(androidx.compose.ui.platform.LocalContext.current, h.at)), onClick = if (h.hasContent) ({ onOpen(Route.Tag(historyId = h.id)) }) else null,
                leading = { Badge(h.mainType.form, h.mainType.icon, h.mainType.tone(), size = 50.dp) }, trailing = { PlainIconButton(D.drawable.ic_close, stringResource(R.string.delete_named, name), { onDelete(h.id) }) })
        }
    }
    if (ui.query.isBlank()) PillButton(stringResource(R.string.clear_history), onClear, icon = D.drawable.ic_delete)
}

val HistoryAction.title: Int get() = when (this) {
    HistoryAction.Read -> R.string.h_read; HistoryAction.Write -> R.string.h_write; HistoryAction.Copy -> R.string.h_copy; HistoryAction.Erase -> R.string.h_erase; HistoryAction.Format -> R.string.h_format; HistoryAction.Wipe -> R.string.h_wipe
    HistoryAction.Restore -> R.string.h_restore; HistoryAction.Edit -> R.string.h_edit; HistoryAction.Password -> R.string.h_password; HistoryAction.Unlock -> R.string.h_unlock; HistoryAction.Lock -> R.string.h_lock; HistoryAction.Shared -> R.string.h_shared
}

@Composable private fun NoResults() = EmptyState(D.drawable.ic_search, stringResource(R.string.library_nothing_found), stringResource(R.string.library_nothing_found_text), form = Form.Inspect)

/** The menu that fans out above the add button. The page behind it fades. */
/** Tapping beside the menu closes it. For screen readers the close button and Back do the same, so the shade has no name of its own. */
@Composable
private fun AddMenu(open: Boolean, onOpen: (Boolean) -> Unit, entries: List<Triple<Int, Int, () -> Unit>>) {
    if (open) Box(Modifier.fillMaxSize().background(Tagalong.colors.surface.copy(alpha = 0.68f)).pointerInput(Unit) { detectTapGestures { onOpen(false) } })
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(end = 16.dp, bottom = 16.dp + LocalBarSpace.current), Alignment.BottomEnd) {
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (open) entries.forEach { (text, icon, act) -> BigButton(stringResource(text), { onOpen(false); act() }, icon = icon, tone = Tones.mint, minHeight = 56.dp) }
            Spacer(Modifier.height(4.dp))
            SideButton(if (open) D.drawable.ic_close else D.drawable.ic_add, stringResource(if (open) D.string.close else D.string.add), { onOpen(!open) }, tone = Tones.primary, size = 68.dp)
        }
    }
}

@Composable
private fun NameDialog(title: String, start: String, onDone: (String) -> Unit, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(start) }
    ConfirmDialog(title, "", stringResource(D.string.save), { onDone(name) }, onClose) { Field(stringResource(D.string.field_name), name, { name = it.take(80) }) }
}
