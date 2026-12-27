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

// Protect

data class ProtectUi(
    val tag: CurrentTag? = null, val password: String = "", val fromPage: Int = 4, val hide: Boolean = false, val stop: Boolean = false, val current: String = "", val knowsPassword: Boolean = false,
) {
    val good get() = TagPassword.parse(password) != null
    val currentGood get() = knowsPassword || TagPassword.parse(current) != null
    val hasPassword get() = tag?.snapshot?.access.let { it == Access.PasswordToRead || it == Access.PasswordToWrite }
    /** Known only after a read. Without one the chip decides when it is touched. */
    val supported get() = tag == null || tag.snapshot.chip.layout != null
    val locked get() = tag?.snapshot?.access == Access.ReadOnly
}

@HiltViewModel
class ProtectViewModel @Inject constructor(bench: TagWorkbench, private val desk: ScanDesk, private val secrets: Secrets) : JobViewModel(bench) {
    private val state = MutableStateFlow(ProtectUi())
    val ui: StateFlow<ProtectUi> = combine(state, desk.current) { s, t -> s.copy(tag = t, knowsPassword = t?.let { desk.passwordFor(it.snapshot.uid) } != null) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ProtectUi(desk.current.value))
    fun change(f: (ProtectUi) -> ProtectUi) = state.update(f)

    fun setPassword() {
        val u = ui.value; val new = TagPassword.parse(u.password) ?: return
        begin(TagJob(JobKind.SetPassword, writes = true) { ops, session ->
            val uid = session.identity.uid
            val old = TagPassword.parse(u.current) ?: desk.passwordFor(uid)
            val pack = ByteArray(2).also(java.security.SecureRandom()::nextBytes)
            // Kept before the write, so a tag that leaves halfway never holds a password nobody knows.
            secrets.rememberPassword(uid, new)
            try { ops.setPassword(new, pack, u.fromPage, u.hide, if (u.stop) 7 else 0, old) }
            catch (e: TagProblemException) { if (!ops.changedSomething) { if (old != null) secrets.rememberPassword(uid, old) else secrets.forgetPassword(uid) }; throw e }
            state.update { it.copy(password = "", current = "") }
            desk.note(HistoryAction.Password, ops, uid, new)
            WriteReport(0, 0, checked = true, locked = false)
        })
    }
    fun removePassword() {
        val u = ui.value
        begin(TagJob(JobKind.RemovePassword, writes = true) { ops, session ->
            val uid = session.identity.uid
            val now = TagPassword.parse(u.current) ?: desk.passwordFor(uid) ?: throw TagProblemException(Problem.PasswordNeeded)
            ops.removePassword(now)
            secrets.forgetPassword(uid); state.update { it.copy(current = "") }
            desk.note(HistoryAction.Unlock, ops, uid)
            WriteReport(0, 0, checked = true, locked = false)
        })
    }
    fun lock() = begin(TagJob(JobKind.Lock, writes = true) { ops, session ->
        val uid = session.identity.uid; val password = desk.passwordFor(uid)
        ops.lockForGood(password); desk.note(HistoryAction.Lock, ops, uid, password)
        WriteReport(0, 0, checked = true, locked = true)
    })
}

@Composable
fun ProtectRoute(part: Int, vm: ProtectViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    ProtectScreen(ui, part, { nav.back() }, vm::change, { vm.setPassword(); nav.open(Route.Touch) }, { vm.removePassword(); nav.open(Route.Touch) }) { vm.lock(); nav.open(Route.Touch) }
}

/** [part] 0 shows everything, 1 only the lock, 2 only removing a password. */
@Composable
fun ProtectScreen(ui: ProtectUi, part: Int = 0, onBack: () -> Unit = {}, onChange: ((ProtectUi) -> ProtectUi) -> Unit = {}, onSet: () -> Unit = {}, onRemove: () -> Unit = {}, onLock: () -> Unit = {}) {
    var paging by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf(part == 2) }
    val passwordProblem = stringResource(R.string.tools_password_format)
    ToolScreen(
        stringResource(if (part == 1) R.string.lock_headline else if (removing) R.string.open_up else R.string.keep_safe), onBack, spacing = 10.dp, subtitle = if (ui.tag != null) tagName(ui.tag) else null,
        actions = { if (part != 1) MoreMenu(listOf(if (removing) MenuEntry(stringResource(R.string.t_password), D.drawable.ic_password) { removing = false } else MenuEntry(stringResource(R.string.t_unpassword), D.drawable.ic_lock_open) { removing = true })) },
        corner = { FormBox(Form.Protect, Tones.pink.container, Modifier.offset(x = 24.dp).size(136.dp)) { Symbol(if (removing) D.drawable.ic_lock_open else D.drawable.ic_lock, Modifier.size(66.dp), tint = Tones.pink.content) } },
    ) {
        if (ui.locked) Note(stringResource(R.string.already_locked), tone = Tones.yellow)
        if (removing) {
            Text(stringResource(R.string.remove_text), Modifier.padding(horizontal = 4.dp), style = Type.body, color = Tagalong.colors.onSurfaceVariant)
            if (ui.knowsPassword) Note(stringResource(R.string.phone_knows))
            Field(stringResource(if (ui.knowsPassword) R.string.other_password else R.string.current_password), ui.current, { v -> onChange { it.copy(current = v.take(8)) } }, secret = true, problem = if (ui.current.isNotEmpty() && TagPassword.parse(ui.current) == null) passwordProblem else null)
            BigButton(stringResource(R.string.t_unpassword), onRemove, Modifier.fillMaxWidth(), D.drawable.ic_lock_open, enabled = ui.currentGood)
        } else if (part != 1) {
            SectionTitle(stringResource(R.string.tools_password), Modifier.padding(start = 4.dp))
            if (!ui.supported) Note(stringResource(R.string.no_password_chip), tone = Tones.yellow)
            val rows = if (ui.hasPassword && !ui.knowsPassword) 5 else 4
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (rows == 5) Field(stringResource(R.string.current_password), ui.current, { v -> onChange { it.copy(current = v.take(8)) } }, shape = segmentShape(0, rows), secret = true)
                Field(stringResource(R.string.new_password), ui.password, { v -> onChange { it.copy(password = v.take(8)) } }, shape = segmentShape(rows - 4, rows), secret = true, problem = if (ui.password.isNotEmpty() && !ui.good) passwordProblem else null)
                ItemRow(stringResource(R.string.protect_from, "%02X".format(ui.fromPage)), segmentShape(rows - 3, rows), subtitle = stringResource(if (ui.fromPage == 4) R.string.from_4 else R.string.from_other, "%02X".format(ui.fromPage)), onClick = { paging = true }, trailing = { Symbol(D.drawable.ic_tune) })
                SwitchRow(stringResource(R.string.hide_too), ui.hide, { v -> onChange { it.copy(hide = v) } }, segmentShape(rows - 2, rows), subtitle = stringResource(if (ui.hide) R.string.hide_on else R.string.hide_off))
                SwitchRow(stringResource(R.string.stop_after), ui.stop, { v -> onChange { it.copy(stop = v) } }, segmentShape(rows - 1, rows), subtitle = stringResource(R.string.stop_after_text))
            }
            Text(stringResource(R.string.password_kept), Modifier.padding(horizontal = 6.dp), style = Type.small, color = Tagalong.colors.onSurfaceVariant)
            val ready = ui.good && ui.supported && !ui.locked
            if (ui.stop) HoldButton(stringResource(R.string.hold_to_set), stringResource(R.string.limit_title), stringResource(R.string.limit_text), stringResource(R.string.set_anyway), onSet, icon = D.drawable.ic_password, enabled = ready)
            else BigButton(stringResource(R.string.set_password), onSet, Modifier.fillMaxWidth(), D.drawable.ic_password, enabled = ready)
        }
        if (part != 2 && !removing) Card(Modifier.fillMaxWidth().padding(top = 14.dp), Tones.dangerSoft, RoundedCornerShape(44.dp)) { Column(Modifier.padding(20.dp), Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Badge(Form.Moment, D.drawable.ic_warning, Tones.danger, size = 60.dp); Spacer(Modifier.width(14.dp)); FitText(stringResource(R.string.t_lock), Type.cardTitle.copy(fontSize = 26.sp, lineHeight = 30.sp), maxLines = 2) }
            Text(stringResource(R.string.lock_text_long), style = Type.lead)
            HoldButton(stringResource(R.string.hold_to_lock), stringResource(R.string.tools_lock_title), stringResource(R.string.tools_lock_text), stringResource(R.string.tools_lock_confirm), onLock, icon = D.drawable.ic_lock, enabled = !ui.locked)
        } }
    }
    if (paging) Sheet({ paging = false }, stringResource(R.string.where_to_start)) {
        Text(stringResource(R.string.where_text), style = Type.body)
        val last = ui.tag?.snapshot?.chip?.layout?.lastUserPage ?: 39
        Text(stringResource(R.string.protect_from, "%02X".format(ui.fromPage)), style = Type.button)
        androidx.compose.material3.Slider(ui.fromPage.toFloat(), { v -> onChange { it.copy(fromPage = v.toInt()) } }, valueRange = 4f..last.toFloat())
        BigButton(stringResource(D.string.done), { paging = false }, Modifier.fillMaxWidth())
    }
}

// Sector keys

data class KeysUi(val keys: List<SectorKey> = emptyList(), val shown: Map<Long, String> = emptyMap(), val open: Set<Int>? = null, val chip: ChipModel? = null, val supported: Boolean = true, val message: Int? = null) {
    val sectors get() = chip?.let(ClassicLayout::sectors) ?: 16
    val covered get() = keys.flatMap { it.sectors }.filter { it < sectors }.toSet()
}

@HiltViewModel
class KeysViewModel @Inject constructor(bench: TagWorkbench, private val secrets: Secrets, nfc: NfcController, @ApplicationContext private val context: Context) : JobViewModel(bench) {
    private val state = MutableStateFlow(KeysUi(supported = nfc.supportsMifareClassic))
    val ui: StateFlow<KeysUi> = combine(state, secrets.keys) { s, k -> s.copy(keys = k) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), state.value)
    fun add(label: String, key: String, keyB: Boolean, sectors: Set<Int>) { viewModelScope.launch { key.hexToBytesOrNull()?.takeIf { it.size == 6 }?.let { secrets.addKey(label, it, keyB, sectors) } } }
    fun delete(id: Long) { viewModelScope.launch { secrets.deleteKey(id) } }
    fun show(id: Long) { viewModelScope.launch { if (id in state.value.shown) state.update { it.copy(shown = it.shown - id) } else secrets.reveal(id)?.let { k -> state.update { it.copy(shown = it.shown + (id to k.toHex(" ").uppercase())) } } } }
    fun test() = begin(TagJob(JobKind.Keys) { ops, _ -> val chip = ops.identify(); val open = ops.openSectors(secrets.keyValues()); state.update { it.copy(open = open, chip = chip) } })
    fun load(uri: Uri) { viewModelScope.launch {
        val found = context.readFile(uri, 200_000)?.decodeToString()?.let(KeyFile::parse).orEmpty()
        found.forEach { secrets.addKey(it.label, it.key, it.keyB, it.sectors) }
        state.update { it.copy(message = if (found.isEmpty()) R.string.keys_bad else R.string.keys_added) }
    } }
}

/** Own keys from a table: name, sectors, A or B, key. Each key says which sectors it opens, so nothing is ever tried out. */
object KeyFile {
    class Entry(val label: String, val sectors: Set<Int>, val keyB: Boolean, val key: ByteArray)
    fun parse(text: String): List<Entry> = Csv.parse(text).rows.mapNotNull { r ->
        val key = r.getOrNull(3)?.hexToBytesOrNull()?.takeIf { it.size == 6 } ?: return@mapNotNull null
        val keyB = when (r[2].trim().uppercase()) { "A" -> false; "B" -> true; else -> return@mapNotNull null }
        val sectors = parseSectors(r[1]) ?: return@mapNotNull null
        Entry(r[0].ifBlank { "Key" }, sectors, keyB, key)
    }.take(200)

    /** "0-5, 8 9" becomes the sectors 0 to 5, 8 and 9. Null when something else is in there. */
    fun parseSectors(text: String): Set<Int>? {
        val parts = text.split(',', ' ', ';').filter { it.isNotBlank() }
        val out = LinkedHashSet<Int>()
        for (p in parts) {
            val ends = p.split('-').map { it.toIntOrNull() ?: return null }
            if (ends.size > 2 || ends.first() > ends.last() || ends.any { it !in 0..39 }) return null
            out += ends.first()..ends.last()
        }
        return out.takeIf { it.isNotEmpty() }
    }
}

@Composable
fun KeysRoute(vm: KeysViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::load) }
    KeysScreen(ui, { nav.back() }, vm::add, vm::delete, vm::show, { vm.test(); nav.open(Route.Touch) }) { pick.launch(arrayOf("text/*", "application/csv", "application/octet-stream")) }
}

@Composable
private fun sectorsText(s: Set<Int>): String {
    val l = s.sorted()
    return when { l.isEmpty() -> stringResource(R.string.no_sector); l.size == 1 -> stringResource(R.string.sector_one, l[0]); l.size == 2 -> stringResource(R.string.sectors_two, l[0], l[1]); l.last() - l.first() == l.size - 1 -> stringResource(R.string.sectors_range, l.first(), l.last()); else -> stringResource(R.string.sectors_list, l.joinToString(", ")) }
}

@Composable
fun KeysScreen(ui: KeysUi, onBack: () -> Unit = {}, onAdd: (String, String, Boolean, Set<Int>) -> Unit = { _, _, _, _ -> }, onDelete: (Long) -> Unit = {}, onShow: (Long) -> Unit = {}, onTest: () -> Unit = {}, onImport: () -> Unit = {}) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }
    var help by rememberSaveable { mutableStateOf(false) }
    val marked = ui.open ?: ui.covered
    ToolScreen(
        if (ui.open != null) stringResource(R.string.n_open, ui.open.size, ui.sectors) else if (ui.keys.isEmpty()) stringResource(R.string.sector_keys) else stringResource(R.string.n_covered, ui.covered.size, ui.sectors), onBack, spacing = 10.dp,
        subtitle = stringResource(R.string.by_sector, (ui.chip ?: ChipModel.Classic1K).label),
        actions = { RoundButton(D.drawable.ic_upload, stringResource(R.string.import_keys), { help = true }); MoreMenu(listOf(MenuEntry(stringResource(R.string.try_card), D.drawable.ic_contactless) { if (ui.supported && ui.keys.isNotEmpty()) onTest() })) },
        bottom = { BigButton(stringResource(R.string.add_key), { adding = true }, Modifier.fillMaxWidth(), D.drawable.ic_add) },
    ) {
        if (!ui.supported) Note(stringResource(R.string.classic_missing_text), title = stringResource(R.string.classic_missing), tone = Tones.yellow)
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(40.dp)) { FlowRow(Modifier.padding(14.dp).fillMaxWidth(), Arrangement.SpaceBetween, Arrangement.spacedBy(6.dp), maxItemsInEachRow = 8) {
            repeat(ui.sectors) { i ->
                val on = i in marked; val tone = if (on) Tones.pink else Tones.quiet
                val text = stringResource(if (on) (if (ui.open != null) R.string.sector_open else R.string.sector_saved) else R.string.sector_none, i)
                Box(Modifier.size(36.dp).background(tone.container, if (on) CircleShape else RoundedCornerShape(11.dp)).clearAndSetSemantics { contentDescription = text }, Alignment.Center) { FitText("$i", Type.label, color = tone.content) }
            }
        } }
        Row(Modifier.padding(horizontal = 6.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            listOf(Triple(if (ui.open != null) R.string.tools_opened else R.string.key_saved, Tones.pink, CircleShape), Triple(if (ui.open != null) R.string.closed else R.string.no_key, Tones.quiet, RoundedCornerShape(5.dp))).forEach { (t, tone, shape) -> Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(16.dp).background(tone.container, shape)); Spacer(Modifier.width(7.dp)); Text(stringResource(t), style = Type.label) } }
        }
        ui.message?.let { AnnouncedText(stringResource(it), style = Type.label) }
        if (ui.keys.isNotEmpty()) {
            SectionTitle(stringResource(R.string.your_keys), Modifier.padding(start = 4.dp, top = 6.dp))
            Segments(ui.keys) { k, shape ->
                val shown = ui.shown[k.id]
                ItemRow(k.label.ifBlank { stringResource(R.string.a_key) }, shape, subtitle = shown ?: (sectorsText(k.sectors) + ", " + (if (k.keyB) "B" else "A")), onClick = { deleting = k.id }, onClickLabel = stringResource(D.string.delete), leading = { Badge(Form.Protect, D.drawable.ic_key, Tones.pink, size = 48.dp) },
                    trailing = { PlainIconButton(if (shown != null) D.drawable.ic_visibility_off else D.drawable.ic_visibility, stringResource(if (shown != null) D.string.hide else D.string.show), { onShow(k.id) }) })
            }
        } else EmptyState(D.drawable.ic_key, stringResource(R.string.no_keys), stringResource(R.string.no_keys_text), form = Form.Protect, tone = Tones.pink)
        Note(stringResource(R.string.keys_note))
    }
    if (adding) {
        var label by rememberSaveable { mutableStateOf("") }; var key by remember { mutableStateOf("") }; var b by rememberSaveable { mutableIntStateOf(0) }; var sectors by rememberSaveable { mutableStateOf("") }
        val keyOk = key.hexToBytesOrNull()?.size == 6; val parsed = KeyFile.parseSectors(sectors)
        Sheet({ adding = false }, stringResource(R.string.add_key)) {
            Field(stringResource(D.string.field_name), label, { label = it.take(60) })
            Field(stringResource(R.string.key_12), key, { v -> key = v.uppercase().filter { it.isDigit() || it in 'A'..'F' }.take(12) }, secret = true, problem = if (key.isNotEmpty() && !keyOk) stringResource(R.string.key_12_problem) else null)
            ConnectedButtons(listOf(stringResource(R.string.key_a), stringResource(R.string.key_b)), b, { b = it })
            Field(stringResource(R.string.which_sectors), sectors, { sectors = it.take(60) }, placeholder = "0-5, 8", problem = if (sectors.isNotEmpty() && parsed == null) stringResource(R.string.sectors_problem) else null)
            BigButton(stringResource(D.string.save), { adding = false; onAdd(label, key, b == 1, parsed!!) }, Modifier.fillMaxWidth(), D.drawable.ic_save, enabled = keyOk && parsed != null)
        }
    }
    deleting?.let { id -> ConfirmDialog(stringResource(R.string.delete_key), stringResource(R.string.delete_key_text), stringResource(D.string.delete), { deleting = null; onDelete(id) }, { deleting = null }, danger = true) }
    if (help) ConfirmDialog(stringResource(R.string.import_keys), stringResource(R.string.import_keys_text), stringResource(R.string.pick_file), { help = false; onImport() }, { help = false })
}
