package dev.xkaper.tagalong.feature.tag

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import dev.xkaper.tagalong.core.ndef.hexToBytesOrNull
import dev.xkaper.tagalong.core.ndef.toHex
import dev.xkaper.tagalong.core.nfc.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MemoryUi(val dump: TagDump? = null, val regions: List<Region> = emptyList(), val query: String = "", val hits: List<Int> = emptyList(), /** Page to new hex text. */ val edits: Map<Int, String> = emptyMap(), val backedUp: Boolean = false) {
    val canEdit get() = dump?.chip?.layout != null
    val goodEdits get() = edits.mapNotNull { (p, t) -> t.hexToBytesOrNull()?.takeIf { it.size == 4 }?.let { p to it } }
    val changed get() = goodEdits.filter { (p, b) -> dump?.unit(p)?.contentEquals(b) == false }
    val badEdits get() = edits.size != goodEdits.size
    val touchesSetup get() = dump?.chip?.layout?.let { l -> changed.any { it.first < l.firstUserPage || it.first > l.lastUserPage } } == true
}

@HiltViewModel
class MemoryViewModel @Inject constructor(private val desk: ScanDesk, private val library: Library, private val bench: TagWorkbench) : ViewModel() {
    private val extra = MutableStateFlow(MemoryUi())
    val ui: StateFlow<MemoryUi> = combine(desk.current, extra) { tag, e -> make(tag, e) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), make(desk.current.value, MemoryUi()))
    private fun make(tag: CurrentTag?, e: MemoryUi) = tag?.snapshot?.dump?.let { d -> e.copy(dump = d, regions = MemoryMap.regions(d), hits = MemoryMap.search(d, e.query)) } ?: e

    fun search(q: String) = extra.update { it.copy(query = q) }
    fun edit(page: Int, text: String?) = extra.update { it.copy(edits = if (text == null) it.edits - page else it.edits + (page to text)) }
    fun backUp() { viewModelScope.launch {
        val t = desk.current.value ?: return@launch
        library.saveDump(t.name.ifBlank { t.snapshot.chip.label }, t.snapshot.dump ?: return@launch)
        extra.update { it.copy(backedUp = true) }
    } }
    fun write(allowSetup: Boolean) {
        val u = ui.value; val uid = desk.current.value?.snapshot?.uid ?: return
        val edits = u.changed.map { (p, b) -> PageWrite(p, b) }
        bench.start(TagJob(JobKind.EditBytes, writes = true) { ops, _ ->
            val password = desk.passwordFor(uid)
            ops.editPages(edits, uid, password, allowSetup)
            extra.update { it.copy(edits = emptyMap()) }
            desk.note(HistoryAction.Edit, ops, uid, password)
        })
    }
}

@Composable
fun MemoryRoute(vm: MemoryViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    MemoryScreen(ui, { nav.back() }, vm::search, { nav.open(Route.Compare) }, { nav.open(Route.SaveDump) }, { nav.open(Route.EditBytes) })
}

@Composable
private fun regionTone(r: Region): Tone = when (r) { Region.Serial -> Tones.pink; Region.Setup -> Tones.yellow; Region.Records -> Tones.mint; Region.Free -> Tones.quiet }
@Composable
private fun regionDot(r: Region): Color = if (r == Region.Records) Tagalong.colors.primary else regionTone(r).container
@Composable
private fun regionName(r: Region) = stringResource(when (r) { Region.Serial -> R.string.region_serial; Region.Setup -> R.string.region_setup; Region.Records -> R.string.region_records; Region.Free -> R.string.region_free })

@Composable
fun MemoryScreen(ui: MemoryUi, onBack: () -> Unit = {}, onSearch: (String) -> Unit = {}, onCompare: () -> Unit = {}, onSave: () -> Unit = {}, onEdit: () -> Unit = {}, startView: Int = 0) {
    var view by rememberSaveable { mutableIntStateOf(startView) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val dump = ui.dump
    val go = { p: Int -> page = p; scope.launch { list.animateScrollToItem(p + 2) }; Unit }
    Screen(
        scroll = false, spacing = 6.dp,
        top = { TopRow(onBack) { RoundButton(if (searching) D.drawable.ic_close else D.drawable.ic_search, stringResource(if (searching) D.string.close else D.string.search), { searching = !searching; onSearch("") }); RoundButton(D.drawable.ic_compare_arrows, stringResource(R.string.compare), onCompare) } },
        bottom = if (dump == null) null else ({
            ButtonRow {
                BigButton(stringResource(R.string.save_dump), onSave, icon = D.drawable.ic_save)
                if (ui.canEdit) BigButton(stringResource(D.string.edit), onEdit, icon = D.drawable.ic_edit, tone = Tones.mint, corner = 24.dp)
            }
        }),
    ) {
        if (searching) SearchField(ui.query, onSearch, stringResource(R.string.search_memory))
        if (dump == null) { Headline(stringResource(R.string.memory)); EmptyState(D.drawable.ic_memory, stringResource(R.string.no_memory), stringResource(R.string.no_memory_text), form = Form.Inspect) }
        else LazyColumn(Modifier.weight(1f), list, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            item {
                Column(Modifier.padding(bottom = 7.dp), Arrangement.spacedBy(10.dp)) {
                    Headline(stringResource(R.string.memory), Modifier.padding(horizontal = 4.dp))
                    MemoryGrid(dump, ui.regions, page, go)
                }
            }
            item {
                Column(Modifier.padding(bottom = 7.dp), Arrangement.spacedBy(8.dp)) {
                    ConnectedButtons(listOf(stringResource(R.string.view_hex), stringResource(R.string.view_text), stringResource(R.string.view_bits)), view, { view = it })
                    if (ui.query.isNotBlank()) {
                        AnnouncedText(if (ui.hits.isEmpty()) stringResource(R.string.no_hits) else androidx.compose.ui.res.pluralStringResource(R.plurals.hits, ui.hits.size, ui.hits.size), style = Type.label)
                        if (ui.hits.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { ui.hits.take(12).forEach { h -> PillButton("%02X".format(h), { go(h) }) } }
                    }
                }
            }
            items(dump.units, key = { it }) { i -> PageRow(dump, i, ui.regions, view, i in ui.hits) }
        }
    }
}

@Composable
private fun MemoryGrid(dump: TagDump, regions: List<Region>, page: Int, onPage: (Int) -> Unit) {
    val dots = Region.entries.associateWith { regionDot(it) }
    val ring = Tagalong.colors.onSurface
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
            FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text(stringResource(if (dump.unitSize == 16) R.string.blocks_bytes else R.string.pages_bytes, dump.units, dump.memory.size), style = Type.item)
                Text(stringResource(if (dump.unitSize == 16) R.string.block_n else R.string.page_n, page), style = Type.label, color = Tagalong.colors.onSurfaceVariant)
            }
            val columns = 27
            val lines = (dump.units + columns - 1) / columns
            val about = stringResource(R.string.map_about, *Region.entries.map { r -> regions.count { it == r } }.toTypedArray())
            Canvas(Modifier.fillMaxWidth().aspectRatio(columns / lines.toFloat()).semantics { contentDescription = about }
                .pointerInput(dump) { detectTapGestures { o -> val c = size.width / columns.toFloat(); val i = (o.y / c).toInt() * columns + (o.x / c).toInt(); if (i in 0 until dump.units) onPage(i) } }) {
                val cell = size.width / columns
                val dot = cell * 0.78f
                for (i in 0 until dump.units) {
                    val at = Offset(i % columns * cell + (cell - dot) / 2, i / columns * cell + (cell - dot) / 2)
                    drawRoundRect(dots.getValue(regions[i]), at, Size(dot, dot), CornerRadius(dot * 0.28f))
                    if (i == page && page != 0) drawRoundRect(ring, at - Offset(2f, 2f), Size(dot + 4, dot + 4), CornerRadius(dot * 0.32f), style = androidx.compose.ui.graphics.drawscope.Stroke(4f))
                }
            }
            FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.spacedBy(6.dp)) {
                Region.entries.forEach { r ->
                    Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(15.dp).background(regionDot(r), RoundedCornerShape(4.dp))); Spacer(Modifier.width(7.dp)); Text(regionName(r), style = Type.label) }
                }
            }
        }
    }
}

/** Rows of one region hang together. */
@Composable
private fun PageRow(dump: TagDump, i: Int, regions: List<Region>, view: Int, hit: Boolean) {
    val first = i == 0 || regions[i - 1] != regions[i]
    val last = i == dump.units - 1 || regions[i + 1] != regions[i]
    val tone = regionTone(regions[i])
    val hidden = i in dump.unreadable
    val bytes = dump.unit(i)
    val name = regionName(regions[i])
    val hiddenText = stringResource(R.string.hidden_page)
    val hex = if (hidden) "?? ".repeat(minOf(4, dump.unitSize)).trim() else bytes.toHex(" ").uppercase()
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(if (first) 14.dp else 4.dp, if (first) 14.dp else 4.dp, if (last) 14.dp else 4.dp, if (last) 14.dp else 4.dp)).background(tone.container)
            .then(if (hit) Modifier.background(tone.content.copy(alpha = 0.16f)) else Modifier).semantics(mergeDescendants = true) { contentDescription = "%02X, %s, %s".format(i, name, if (hidden) hiddenText else hex) }.padding(14.dp, 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("%02X".format(i), Modifier.widthIn(min = 44.dp), style = Type.code, color = tone.content.copy(alpha = 0.78f))
        val text = when { hidden -> hiddenText; view == 1 -> MemoryMap.ascii(bytes); view == 2 -> MemoryMap.bits(bytes); else -> hex }
        val small = if (view == 2 || dump.unitSize == 16) 12.sp else 16.sp
        Text(text, Modifier.weight(1f), style = Type.code.copy(fontSize = small), color = tone.content)
        if (view == 0 && dump.unitSize == 4 && !hidden) Text(MemoryMap.ascii(bytes), style = Type.code, color = tone.content)
    }
}

@Composable
fun EditBytesRoute(vm: MemoryViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    EditBytesScreen(ui, { nav.back() }, vm::edit, vm::backUp, { vm.write(it); nav.open(Route.Touch) }, { nav.open(Route.Scan) })
}

@Composable
fun EditBytesScreen(ui: MemoryUi, onBack: () -> Unit = {}, onEdit: (Int, String?) -> Unit = { _, _ -> }, onBackUp: () -> Unit = {}, onWrite: (Boolean) -> Unit = {}, onScan: () -> Unit = {}) {
    val dump = ui.dump
    var open by rememberSaveable { mutableStateOf<Int?>(null) }
    var allowSetup by rememberSaveable { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val layout = dump?.chip?.layout
    ToolScreen(stringResource(R.string.edit_bytes), onBack, headlineSize = 48.sp, bottom = if (layout == null) null else ({
        val n = ui.changed.size
        if (ui.touchesSetup) HoldButton(stringResource(R.string.hold_to_write), stringResource(R.string.setup_title), stringResource(R.string.setup_text), stringResource(R.string.write_anyway), { onWrite(true) }, enabled = !ui.badEdits, icon = D.drawable.ic_warning)
        else BigButton(if (n == 0) stringResource(R.string.no_changes) else androidx.compose.ui.res.pluralStringResource(R.plurals.write_pages, n, n), { confirm = true }, Modifier.fillMaxWidth(), D.drawable.ic_contactless, enabled = n > 0 && !ui.badEdits)
    })) {
        if (layout == null || dump == null) { EmptyState(D.drawable.ic_memory, stringResource(R.string.read_first), stringResource(R.string.edit_first_text), form = Form.Expert, tone = Tones.green) { PillButton(stringResource(D.string.scan_a_tag), onScan, icon = D.drawable.ic_contactless, tone = Tones.primary) }; return@ToolScreen }
        Text(stringResource(R.string.edit_intro), style = Type.body, color = Tagalong.colors.onSurfaceVariant)
        ItemRow(stringResource(if (ui.backedUp) R.string.backed_up else R.string.back_up_first), RoundedCornerShape(24.dp), subtitle = stringResource(R.string.back_up_text), onClick = if (ui.backedUp) null else onBackUp, leading = { RowIcon(if (ui.backedUp) D.drawable.ic_check else D.drawable.ic_save) })
        SwitchRow(stringResource(R.string.allow_setup), allowSetup, { on -> allowSetup = on; if (!on) ui.edits.keys.filter { it < layout.firstUserPage || it > layout.lastUserPage }.forEach { onEdit(it, null) } }, RoundedCornerShape(24.dp), subtitle = stringResource(R.string.allow_setup_text), icon = D.drawable.ic_warning)
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            // Pages 0 and 1 hold the serial number, which nobody can change.
            val pages = (if (allowSetup) 2 until dump.units else layout.firstUserPage..layout.lastUserPage).toList()
            pages.forEachIndexed { i, p ->
                val edited = ui.edits[p]
                val shown = edited ?: dump.unit(p).toHex(" ").uppercase()
                if (open == p) {
                    val bad = edited != null && edited.hexToBytesOrNull()?.size != 4
                    Field(stringResource(R.string.page_hex, "%02X".format(p)), shown, { onEdit(p, it.uppercase().filter { c -> c.isDigit() || c in 'A'..'F' || c == ' ' }.take(11)) }, shape = segmentShape(i, pages.size), style = Type.code,
                        problem = if (bad) stringResource(R.string.four_bytes) else null, trailing = { PlainIconButton(D.drawable.ic_close, stringResource(R.string.put_back), { onEdit(p, null); open = null }) })
                } else {
                    val changed = edited != null && ui.changed.any { it.first == p }
                    val setup = p < layout.firstUserPage || p > layout.lastUserPage
                    val tone = if (changed) Tones.mint else if (setup) Tones.yellow else Tones.row
                    Row(Modifier.fillMaxWidth().clip(segmentShape(i, pages.size)).background(tone.container).clickable(onClickLabel = stringResource(D.string.edit)) { open = p }.heightIn(min = 48.dp).padding(14.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("%02X".format(p), Modifier.widthIn(min = 44.dp), style = Type.code, color = tone.content.copy(alpha = 0.78f))
                        Text(shown, Modifier.weight(1f), style = Type.code, color = tone.content)
                        Text(if (changed) stringResource(R.string.changed) else MemoryMap.ascii(dump.unit(p)), style = if (changed) Type.label else Type.code, color = tone.content)
                    }
                }
            }
        }
    }
    if (confirm) ConfirmDialog(stringResource(R.string.write_bytes_title), stringResource(R.string.write_bytes_text), stringResource(R.string.touch_and_write), { confirm = false; onWrite(false) }, { confirm = false }, extra = if (ui.backedUp) null else ({ PillButton(stringResource(R.string.back_up_first), onBackUp, icon = D.drawable.ic_save) }))
}
