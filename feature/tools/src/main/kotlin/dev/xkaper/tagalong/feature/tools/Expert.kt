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

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

// Raw commands

data class ConsoleLine(val sent: Boolean, val hex: String, val command: CommandInfo? = null, /** The answer, and the command it belongs to. */ val answer: ByteArray? = null, val problem: Int? = null)
data class ConsoleUi(val lines: List<ConsoleLine> = emptyList(), val chip: ChipModel? = null, val connected: Boolean = false, val history: List<String> = emptyList(), val saved: Boolean = false)

@HiltViewModel
class ConsoleViewModel @Inject constructor(bench: TagWorkbench, @ApplicationContext private val context: Context) : JobViewModel(bench) {
    private val state = MutableStateFlow(ConsoleUi())
    val ui: StateFlow<ConsoleUi> = state
    private var queue = Channel<ByteArray>(20)

    init { viewModelScope.launch { bench.state.collect { s ->
        val mine = when (s) { is BenchState.Done -> s.job; is BenchState.Interrupted -> s.job; is BenchState.Failed -> s.job; else -> return@collect }
        if (mine === job) { state.update { it.copy(connected = false) }; bench.retry() }
    } } }

    /** Stays with the tag and sends what the user types, one command at a time. */
    fun listen() = begin(TagJob(JobKind.Console, writes = true) { ops, session ->
        val chip = ops.identify()
        state.update { it.copy(chip = chip, connected = true) }
        while (true) {
            val command = withTimeoutOrNull(500) { queue.receive() }
            if (command == null) { if (!session.isPresent()) return@TagJob null; continue }
            val info = NtagCommands.describe(command).takeIf { chip.family == ChipFamily.Type2 }
            try { val a = ops.raw(command); add(ConsoleLine(false, a.toHex(" ").uppercase(), info, a)) }
            catch (_: TagRefusedException) { add(ConsoleLine(false, "", info, problem = R.string.said_no)) }
            catch (e: TagLostException) { add(ConsoleLine(false, "", info, problem = R.string.moved_away)); throw e }
        }
        @Suppress("UNREACHABLE_CODE") null
    })
    fun stop() { job?.let(bench::cancel); queue.close(); queue = Channel(20) }
    private fun add(l: ConsoleLine) = state.update { it.copy(lines = (it.lines + l).takeLast(300), saved = false) }

    fun send(text: String) {
        val bytes = text.hexToBytesOrNull()?.takeIf { it.isNotEmpty() } ?: return
        val info = NtagCommands.describe(bytes)
        // A password in a login command is not kept on screen or in the history.
        val shown = if (info?.kind == CommandKind.PasswordAuth) "1B •• •• •• ••" else bytes.toHex(" ").uppercase()
        add(ConsoleLine(true, shown, info))
        if (info?.kind != CommandKind.PasswordAuth) state.update { it.copy(history = (listOf(shown) + it.history - shown).distinct().take(20)) }
        if (!queue.trySend(bytes).isSuccess) add(ConsoleLine(false, "", problem = R.string.queue_full))
    }
    fun save(uri: Uri) { viewModelScope.launch { val ok = context.writeFile(uri, state.value.lines.joinToString("\n") { (if (it.sent) "> " else "< ") + it.hex }.encodeToByteArray()); state.update { it.copy(saved = ok) } } }
}

@Composable
fun ConsoleRoute(vm: ConsoleViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { it?.let(vm::save) }
    DisposableEffect(Unit) { vm.listen(); onDispose { vm.stop() } }
    ConsoleScreen(ui, { nav.back() }, vm::send, { save.launch("chip-talk.txt") })
}

@Composable
private fun explain(l: ConsoleLine, chip: ChipModel?): String? {
    if (l.problem != null) return stringResource(l.problem)
    val c = l.command
    if (l.sent) return when (c?.kind) {
        CommandKind.GetVersion -> stringResource(R.string.c_version); CommandKind.Read -> stringResource(R.string.c_read, c.page); CommandKind.FastRead -> stringResource(R.string.c_fast, c.page, c.endPage); CommandKind.Write -> stringResource(R.string.c_write, c.page)
        CommandKind.ReadCounter -> stringResource(R.string.c_counter); CommandKind.ReadSignature -> stringResource(R.string.c_signature); CommandKind.PasswordAuth -> stringResource(R.string.c_login); null -> null
    }
    val a = l.answer ?: return null
    return when (c?.kind) {
        CommandKind.GetVersion -> chip?.let { m -> listOfNotNull(m.maker, m.label, m.layout?.let { pluralStringResource(D.plurals.bytes, it.userBytes, it.userBytes) }).joinToString(", ") }
        CommandKind.Read, CommandKind.FastRead -> pluralStringResource(R.plurals.n_pages, a.size / 4, a.size / 4) + if (c.page == 0) stringResource(R.string.with_serial) else ""
        CommandKind.ReadCounter -> NtagCommands.parseCounter(a)?.let { pluralStringResource(R.plurals.taps, it, it) }
        CommandKind.ReadSignature -> pluralStringResource(D.plurals.bytes, a.size, a.size)
        CommandKind.Write -> stringResource(R.string.accepted); CommandKind.PasswordAuth -> stringResource(R.string.login_ok); null -> pluralStringResource(D.plurals.bytes, a.size, a.size)
    }
}

/** Always dark, like a terminal. */
@Composable
fun ConsoleScreen(ui: ConsoleUi, onBack: () -> Unit = {}, onSend: (String) -> Unit = {}, onSave: () -> Unit = {}, start: String = "") {
    var text by rememberSaveable { mutableStateOf(start) }
    var history by rememberSaveable { mutableStateOf(false) }
    var warn by rememberSaveable { mutableStateOf<String?>(null) }
    val dark = Color(0xFF07130D); val panel = Color(0xFF14211A); val quiet = Color(0xFF22342A); val on = Color(0xFFDFEDE1); val mint = Tagalong.extra.barMint; val ink = Color(0xFF00210F)
    val button = Tone(quiet, on)
    val bytes = text.hexToBytesOrNull()?.takeIf { it.isNotEmpty() }
    val submit = { v: String -> onSend(v); text = "" }
    val go = {
        val b = bytes
        // Anything that writes outside the records, or that this app does not know, gets a warning first.
        if (b != null) { if (NtagCommands.isRisky(b, ui.chip?.layout) || (ui.chip?.family == ChipFamily.Type2 || ui.chip == null) && NtagCommands.describe(b) == null || ui.chip != null && ui.chip.family != ChipFamily.Type2) warn = text else submit(text) }
    }
    val scroll = rememberScrollState()
    val still = LocalReduceMotion.current
    // Follows the talk to its end: when a line comes in, and when the keyboard takes away room.
    LaunchedEffect(ui.lines) { if (ui.lines.isNotEmpty()) snapshotFlow { scroll.maxValue }.collectLatest { if (still) scroll.scrollTo(it) else scroll.animateScrollTo(it) } }
    Screen(
        background = dark, contentColor = on, spacing = 8.dp, scrollState = scroll, top = { TopRow(onBack, tone = button) { RoundButton(D.drawable.ic_history, stringResource(R.string.past_commands), { history = true }, tone = button, enabled = ui.history.isNotEmpty()); RoundButton(if (ui.saved) D.drawable.ic_check else D.drawable.ic_save, stringResource(R.string.save_talk), onSave, tone = button, enabled = ui.lines.isNotEmpty()) } },
        bottomBackground = panel,
        bottom = {
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { listOf(R.string.q_version to "60", R.string.q_read to "30 04", R.string.q_fast to "3A 04 0F", R.string.q_signature to "3C 00", R.string.q_counter to "39 02").forEach { (l, c) -> PillButton(stringResource(l), { text = c }, tone = button) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val label = stringResource(R.string.command_hex)
                androidx.compose.foundation.text.BasicTextField(
                    text, { v -> text = v.uppercase().filter { it.isDigit() || it in 'A'..'F' || it == ' ' }.take(800) }, Modifier.weight(1f).background(dark, CircleShape).heightIn(min = 66.dp).padding(22.dp, 20.dp).semantics { contentDescription = label }, textStyle = Type.code.copy(color = mint, fontSize = 19.sp), cursorBrush = androidx.compose.ui.graphics.SolidColor(mint),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false, imeAction = androidx.compose.ui.text.input.ImeAction.Send), keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { go() }),
                    decorationBox = { inner -> Box { if (text.isEmpty()) Text(label, style = Type.body, color = on.copy(alpha = 0.66f)); inner() } },
                )
                SideButton(D.drawable.ic_arrow_forward, stringResource(R.string.send_command), go, tone = Tone(mint, ink), enabled = bytes != null)
            }
        },
    ) {
        Headline(stringResource(R.string.talk_to_chip), Modifier.padding(horizontal = 4.dp), 50.sp, mint)
        AnnouncedText(if (ui.connected) stringResource(R.string.connected, ui.chip?.takeIf { it != ChipModel.Unknown }?.label ?: stringResource(R.string.tools_a_tag)) else stringResource(R.string.hold_tag), Modifier.padding(horizontal = 4.dp), style = Type.label, color = on)
        ui.lines.forEach { l ->
            Box(Modifier.fillMaxWidth(), if (l.sent) Alignment.CenterEnd else Alignment.CenterStart) {
                val tone = if (l.sent) Tone(mint, ink) else if (l.problem != null) Tone(Color(0xFF93000A), Color(0xFFFFDAD6)) else button
                Column(Modifier.widthIn(max = 300.dp).background(tone.container, if (l.sent) RoundedCornerShape(20.dp, 20.dp, 4.dp, 20.dp) else RoundedCornerShape(20.dp, 20.dp, 20.dp, 4.dp)).semantics(mergeDescendants = true) {}.padding(16.dp, 10.dp)) {
                    if (l.hex.isNotEmpty()) Text(l.hex, style = Type.code, color = tone.content)
                    explain(l, ui.chip)?.let { Text(it, style = Type.small, color = tone.content.copy(alpha = if (l.sent) 1f else 0.85f)) }
                }
            }
        }
    }
    if (history) Sheet({ history = false }, stringResource(R.string.past_commands)) { Segments(ui.history) { h, shape -> ItemRow(h, shape, onClick = { text = h; history = false }) } }
    warn?.let { w ->
        val type2 = ui.chip?.family == ChipFamily.Type2 || ui.chip == null
        val setup = w.hexToBytesOrNull()?.let { NtagCommands.isRisky(it, ui.chip?.layout) } == true
        if (setup) Sheet({ warn = null }, stringResource(R.string.risky_title)) { Text(stringResource(R.string.risky_text), style = Type.body); HoldButton(stringResource(R.string.hold_to_send), stringResource(R.string.risky_title), stringResource(R.string.risky_text), stringResource(R.string.send_anyway), { warn = null; submit(w) }, icon = D.drawable.ic_warning) }
        else ConfirmDialog(stringResource(R.string.unknown_command), stringResource(if (type2) R.string.unknown_command_text else R.string.other_chip_text), stringResource(R.string.send_anyway), { warn = null; submit(w) }, { warn = null }, danger = true)
    }
}

// Serial and counter in links

data class MirrorUi(val url: String = "", val serial: Boolean = true, val counter: Boolean = true, val uid: ByteArray = byteArrayOf(4, 0, 0, 0, 0, 0, 0), val taps: Int = 0, val fromTag: Boolean = false) {
    val mirror get() = when { serial && counter -> Mirror.Both; serial -> Mirror.Serial; counter -> Mirror.Counter; else -> Mirror.None }
    val full get() = RecordCodec.withScheme(url.trim())
    val good get() = mirror != Mirror.None && RecordCodec.isWebAddress(full) && '#' !in full
}

@HiltViewModel
class MirrorViewModel @Inject constructor(bench: TagWorkbench, private val desk: ScanDesk) : JobViewModel(bench) {
    private val state = MutableStateFlow(MirrorUi().let { u -> desk.current.value?.snapshot?.takeIf { it.chip.hasTapCounter && it.uid.size == 7 }?.let { u.copy(uid = it.uid, taps = it.taps ?: 0, fromTag = true) } ?: u })
    val ui: StateFlow<MirrorUi> = state
    fun change(f: (MirrorUi) -> MirrorUi) = state.update(f)
    fun write() { val u = state.value; begin(TagJob(JobKind.MirrorLink, writes = true) { ops, session ->
        val uid = session.identity.uid; val password = desk.passwordFor(uid)
        ops.writeMirroredLink(u.full, u.mirror, password); desk.note(HistoryAction.Write, ops, uid, password)
        WriteReport(1, 0, checked = true, locked = false)
    }) }
}

@Composable
fun LinkMirrorRoute(vm: MirrorViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    LinkMirrorScreen(ui, { nav.back() }, vm::change) { vm.write(); nav.open(Route.Touch) }
}

@Composable
fun LinkMirrorScreen(ui: MirrorUi, onBack: () -> Unit = {}, onChange: ((MirrorUi) -> MirrorUi) -> Unit = {}, onWrite: () -> Unit = {}) {
    var asking by rememberSaveable { mutableStateOf(false) }
    ToolScreen(stringResource(R.string.new_link), onBack, spacing = 10.dp, bottom = { BigButton(stringResource(R.string.tools_write_to_tag), { asking = true }, Modifier.fillMaxWidth(), D.drawable.ic_contactless, enabled = ui.good) }) {
        val hex = MirrorPlan.preview(ui.mirror, ui.uid, ui.taps)
        Card(Modifier.fillMaxWidth(), Tones.green, RoundedCornerShape(44.dp)) { Column(Modifier.padding(24.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(6.dp)) {
            val code = Type.code.copy(fontSize = 20.sp, lineHeight = 28.sp)
            @Composable fun Chip(text: String, tone: Tone) = Text(text, Modifier.background(tone.container, RoundedCornerShape(10.dp)).padding(8.dp, 3.dp), style = code, color = tone.content)
            Text(ui.url.trim().removePrefix("https://").ifEmpty { stringResource(R.string.your_site) }, style = code)
            if (ui.serial) Chip(hex.take(14), Tones.pink)
            if (ui.serial && ui.counter) Text("x", style = code)
            if (ui.counter) Chip(hex.takeLast(6), Tones.yellow)
        } }
        FlowRow(Modifier.padding(horizontal = 6.dp), Arrangement.spacedBy(18.dp)) {
            if (ui.serial) Legend(Tones.pink.container, stringResource(R.string.serial_short)); if (ui.counter) Legend(Tones.yellow.container, stringResource(R.string.tap_n_hex, ui.taps))
        }
        if (!ui.fromTag) Text(stringResource(R.string.example_values), Modifier.padding(horizontal = 6.dp), style = Type.small, color = Tagalong.colors.onSurfaceVariant)
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SwitchRow(stringResource(R.string.add_serial), ui.serial, { v -> onChange { it.copy(serial = v) } }, segmentShape(0, 2), subtitle = stringResource(R.string.add_serial_text), icon = D.drawable.ic_fingerprint)
            SwitchRow(stringResource(R.string.add_count), ui.counter, { v -> onChange { it.copy(counter = v) } }, segmentShape(1, 2), subtitle = stringResource(R.string.add_count_text), icon = D.drawable.ic_speed)
        }
        Field(stringResource(R.string.your_link), ui.url, { v -> onChange { it.copy(url = v.trim().take(400)) } }, keyboard = androidx.compose.ui.text.input.KeyboardType.Uri, placeholder = "https://", problem = if (ui.url.isNotBlank() && !RecordCodec.isWebAddress(ui.full)) stringResource(D.string.problem_url) else if ('#' in ui.url) stringResource(R.string.no_hash) else null)
        Text(stringResource(R.string.mirror_text), Modifier.padding(horizontal = 6.dp), style = Type.body, color = Tagalong.colors.onSurfaceVariant)
    }
    if (asking) ConfirmDialog(stringResource(R.string.mirror_title), stringResource(R.string.mirror_ask), stringResource(R.string.tools_write_to_tag), { asking = false; onWrite() }, { asking = false })
}

@Composable
private fun Legend(color: Color, text: String) = Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(16.dp).background(color, RoundedCornerShape(5.dp))); Spacer(Modifier.width(7.dp)); Text(text, style = Type.label) }

// Send scans to a URL

data class WebhookUi(val on: Boolean = false, val url: String = "", val method: String = "POST", val request: WebRequest? = null, val fromTag: Boolean = false, val items: List<WebhookItem> = emptyList(), val testing: Boolean = false, val result: WebResult? = null) { val allowed get() = WebRequest.isAllowed(url) }

@HiltViewModel
class WebhookViewModel @Inject constructor(private val store: SettingsStore, private val queue: WebhookQueue, private val desk: ScanDesk) : androidx.lifecycle.ViewModel() {
    private data class Local(val url: String? = null, val testing: Boolean = false, val result: WebResult? = null)
    private val local = MutableStateFlow(Local())
    val ui: StateFlow<WebhookUi> = combine(store.settings, local, queue.items, desk.current) { s, l, i, t -> val url = l.url ?: s.webhookUrl; WebhookUi(s.webhookOn, url, s.webhookMethod, sample(url, s.webhookMethod, t), t != null, i, l.testing, l.result) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), WebhookUi())

    /** The real message for the tag at hand, or an example built the same way. */
    private fun sample(url: String, method: String, t: CurrentTag?) = t?.let { WebRequest.forScan(url, method, it.snapshot) } ?: WebRequest.forScan(url, method, byteArrayOf(4, 1, 2, 3, 4, 5, 6), "NTAG215", 0, 1)
    fun url(v: String) { local.update { it.copy(url = v.trim(), result = null) }; viewModelScope.launch { store.update { it.copy(webhookUrl = v.trim(), webhookOn = it.webhookOn && WebRequest.isAllowed(v)) } } }
    fun on(v: Boolean) { viewModelScope.launch { store.update { it.copy(webhookOn = v && WebRequest.isAllowed(it.webhookUrl)) } } }
    fun method(m: String) { viewModelScope.launch { store.update { it.copy(webhookMethod = m) } } }
    fun test() { val r = ui.value.request ?: return; viewModelScope.launch { local.update { it.copy(testing = true, result = null) }; val a = queue.send(r); local.update { it.copy(testing = false, result = a) } } }
    fun retry(id: Long) { viewModelScope.launch { queue.retry(id) } }
    fun remove(id: Long) { viewModelScope.launch { queue.remove(id) } }
    fun clear() { viewModelScope.launch { queue.clearFinished() } }
}

@Composable
fun WebhookRoute(vm: WebhookViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    WebhookScreen(ui, { nav.back() }, vm::on, vm::url, vm::method, vm::test, vm::retry, vm::remove, vm::clear)
}

@Composable
fun WebhookScreen(ui: WebhookUi, onBack: () -> Unit = {}, onSwitch: (Boolean) -> Unit = {}, onUrl: (String) -> Unit = {}, onMethod: (String) -> Unit = {}, onTest: () -> Unit = {}, onRetry: (Long) -> Unit = {}, onRemove: (Long) -> Unit = {}, onClear: () -> Unit = {}) {
    var queue by rememberSaveable { mutableStateOf(false) }
    val waiting = ui.items.count { it.state == WebhookState.Waiting }
    ToolScreen(
        stringResource(R.string.send_it_on), onBack, spacing = 8.dp, actions = { RoundButton(D.drawable.ic_history, stringResource(R.string.queue), { queue = true }) },
        corner = { Badge(Form.Expert, D.drawable.ic_web, Tones.mint, size = 98.dp, iconSize = 52.dp) },
        bottom = { BigButton(stringResource(if (ui.testing) R.string.sending else R.string.send_test), onTest, Modifier.fillMaxWidth(), D.drawable.ic_send, enabled = ui.allowed && !ui.testing) },
    ) {
        val x = Tagalong.extra
        SwitchRow(stringResource(R.string.send_every), ui.on, onSwitch, RoundedCornerShape(40.dp), subtitle = stringResource(if (ui.allowed || ui.on) R.string.waits_offline else R.string.address_first), tone = Tones.green, enabled = ui.allowed, art = { SwitchArt(ui.on, ui.allowed, if (ui.on) Color.Transparent else x.deepButton, x.onBar, outline = x.onBar) })
        Field(stringResource(R.string.address), ui.url, onUrl, keyboard = androidx.compose.ui.text.input.KeyboardType.Uri, placeholder = "https://", problem = if (ui.url.isNotBlank() && !ui.allowed) stringResource(R.string.https_only) else null)
        val methods = listOf("POST", "PUT", "GET")
        ConnectedButtons(methods, methods.indexOf(ui.method), { onMethod(methods[it]) })
        SectionTitle(stringResource(R.string.what_gets_sent), Modifier.padding(start = 4.dp, top = 6.dp))
        val r = ui.request
        Card(Modifier.fillMaxWidth(), Tone(x.codeBackground, x.onCode), RoundedCornerShape(36.dp)) { Text(r?.body ?: r?.url?.takeIf { ui.url.isNotBlank() } ?: stringResource(R.string.address_first), Modifier.padding(22.dp), style = Type.code) }
        Text(stringResource(if (ui.fromTag) R.string.sent_real else R.string.sent_example), Modifier.padding(horizontal = 6.dp), style = Type.small, color = Tagalong.colors.onSurfaceVariant)
        ui.result?.let { a ->
            val tone = if (a.ok) Tones.mint else Tones.dangerSoft
            Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { ItemRow(stringResource(if (a.ok) R.string.test_worked else R.string.test_failed), RoundedCornerShape(36.dp), subtitle = a.code?.let { stringResource(R.string.code_in, it, a.millis) } ?: stringResource(R.string.no_answer), tone = tone, leading = { Badge(if (a.ok) Form.Everyday else Form.Moment, if (a.ok) D.drawable.ic_check else D.drawable.ic_warning, Tone(tone.content, tone.container), size = 46.dp) }) }
        }
        if (waiting > 0) Note(pluralStringResource(R.plurals.n_waiting, waiting, waiting)) { PillButton(stringResource(R.string.queue), { queue = true }, Modifier.padding(top = 10.dp), D.drawable.ic_history) }
    }
    if (queue) Sheet({ queue = false }, stringResource(R.string.queue)) {
        if (ui.items.isEmpty()) Text(stringResource(R.string.queue_empty), style = Type.body)
        Segments(ui.items) { i, shape ->
            val state = when (i.state) { WebhookState.Sent -> stringResource(R.string.code_in, i.code ?: 0, i.millis ?: 0L); WebhookState.Waiting -> pluralStringResource(R.plurals.waiting_tries, i.tries, i.tries); WebhookState.Failed -> i.code?.let { stringResource(R.string.gave_up_code, it) } ?: stringResource(R.string.gave_up) }
            ItemRow(i.host, shape, subtitle = dayAndTimeText(i.at).replaceFirstChar(Char::uppercase) + "\n" + state, leading = { RowIcon(when (i.state) { WebhookState.Sent -> D.drawable.ic_check; WebhookState.Waiting -> D.drawable.ic_schedule; WebhookState.Failed -> D.drawable.ic_warning }) },
                trailing = { if (i.state != WebhookState.Sent) PlainIconButton(D.drawable.ic_restart_alt, stringResource(R.string.try_now), { onRetry(i.id) }); PlainIconButton(D.drawable.ic_close, stringResource(D.string.delete), { onRemove(i.id) }) })
        }
        if (ui.items.any { it.state != WebhookState.Waiting }) PillButton(stringResource(R.string.clear_finished), onClear, icon = D.drawable.ic_delete)
    }
}
