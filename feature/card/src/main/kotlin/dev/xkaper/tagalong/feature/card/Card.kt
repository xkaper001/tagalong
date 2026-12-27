package dev.xkaper.tagalong.feature.card

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
import dev.xkaper.tagalong.core.data.*
import dev.xkaper.tagalong.core.data.Library
import dev.xkaper.tagalong.core.designsystem.*
import dev.xkaper.tagalong.core.designsystem.Card
import dev.xkaper.tagalong.core.designsystem.R as D
import dev.xkaper.tagalong.core.ndef.*
import dev.xkaper.tagalong.core.nfc.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CardUi(val cards: List<ShareCard> = emptyList(), val chosenId: Long? = null, val sharing: Boolean = false, val reads: Int = 0, val nfc: NfcStatus = NfcStatus.On, val canShare: Boolean = true, val loaded: Boolean = true) {
    val chosen get() = cards.firstOrNull { it.id == chosenId } ?: cards.firstOrNull()
}

@HiltViewModel
class CardViewModel @Inject constructor(library: Library, private val nfc: NfcController, private val desk: ScanDesk) : ViewModel() {
    private val chosen = MutableStateFlow<Long?>(null)
    private val before = SharedTag.reads.value
    val ui: StateFlow<CardUi> = combine(library.cards, chosen, nfc.sharing, SharedTag.reads, nfc.status) { c, id, s, r, n -> CardUi(c, id, s, r - before, n, nfc.canBeATag) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CardUi(loaded = false))

    init { viewModelScope.launch { ui.collect { u -> if (u.sharing) u.chosen?.let(::load) ?: nfc.setSharing(false) } } }
    private var loaded: ShareCard? = null
    private fun load(card: ShareCard) { if (loaded != card || SharedTag.emulator == null) { loaded = card; SharedTag.emulator = runCatching { Type4Emulator(NdefCodec.encode(card.records)) }.getOrNull() } }

    fun choose(id: Long) { chosen.value = id }
    fun share(on: Boolean) { val c = ui.value.chosen; if (on && c != null) { load(c); nfc.setSharing(true) } else stop() }
    fun stop() { nfc.setSharing(false); SharedTag.emulator = null; loaded = null }
    fun toBuilder() { ui.value.chosen?.let { c -> desk.edit { Build(c.records.mapNotNull(RecordCodec::decode)) } } }
    override fun onCleared() = stop()
}

@Composable
fun CardRoute(vm: CardViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    CardScreen(ui, { nav.back() }, vm::choose, vm::share, { nav.open(Route.EditCard(it)) }, { vm.toBuilder(); nav.open(Route.Qr()) })
}

@Composable
fun CardScreen(ui: CardUi, onBack: () -> Unit = {}, onChoose: (Long) -> Unit = {}, onShare: (Boolean) -> Unit = {}, onEdit: (Long?) -> Unit = {}, onQr: () -> Unit = {}) {
    val c = ui.chosen
    ToolScreen(
        stringResource(R.string.card_be_the_tag), onBack, headlineMaxLines = 1, spacing = 8.dp,
        actions = { if (c != null) { RoundButton(D.drawable.ic_edit, stringResource(R.string.edit_card), { onEdit(c.id) }); RoundButton(D.drawable.ic_qr_code_2, stringResource(R.string.card_show_qr), onQr) } },
        bottom = { BigButton(stringResource(R.string.card_new_card), { onEdit(null) }, Modifier.fillMaxWidth(), D.drawable.ic_add, Tones.mint) },
    ) {
        if (c == null) { if (ui.loaded) EmptyState(D.drawable.ic_credit_card, stringResource(R.string.no_card), stringResource(R.string.no_card_text), form = Form.Featured, tone = Tones.pink) }
        else {
            Card(Modifier.fillMaxWidth().padding(top = 6.dp), Tones.pink, RoundedCornerShape(40.dp)) {
                Box(Modifier.fillMaxWidth().heightIn(min = 228.dp)) {
                    FormBox(Form.Everyday, Tagalong.extra.tertiaryStrong, Modifier.align(Alignment.TopEnd).offset(44.dp, (-54).dp).size(214.dp)) { Symbol(D.drawable.ic_contactless, Modifier.offset((-10).dp, 12.dp).size(74.dp)) }
                    Column(Modifier.align(Alignment.BottomStart).padding(24.dp).padding(top = 60.dp)) {
                        Headline(c.title, Modifier.fillMaxWidth(0.72f), 44.sp, Tones.pink.content, maxLines = 3)
                        if (c.subtitle.isNotBlank()) Text(c.subtitle, Modifier.padding(top = 6.dp), style = Type.label)
                    }
                }
            }
            val g = Tones.green
            val x = Tagalong.extra
            val possible = ui.canShare && ui.nfc == NfcStatus.On
            SwitchRow(
                stringResource(if (ui.sharing) R.string.sharing_now else R.string.share_card), ui.sharing, onShare, RoundedCornerShape(40.dp), tone = g, enabled = possible,
                subtitle = when { !possible -> stringResource(if (ui.canShare && ui.nfc == NfcStatus.Off) R.string.nfc_off else R.string.cannot_share); ui.sharing && ui.reads > 0 -> pluralStringResource(R.plurals.read_times, ui.reads, ui.reads); else -> stringResource(R.string.while_on) },
                art = { SwitchArt(ui.sharing, possible, if (ui.sharing) x.barMint else x.deepButton, if (ui.sharing) x.bar else x.barMint, check = true) },
            )
            if (ui.sharing) AnnouncedText(stringResource(R.string.reading_paused), Modifier.padding(horizontal = 6.dp), style = Type.small, color = Tagalong.colors.onSurfaceVariant)
            val others = ui.cards.filter { it.id != c.id }
            if (others.isNotEmpty()) {
                SectionTitle(stringResource(R.string.switch_to), Modifier.padding(start = 4.dp, top = 10.dp))
                Segments(others) { o, shape -> ItemRow(o.title, shape, subtitle = o.subtitle.ifBlank { null }, onClick = { onChoose(o.id) }, leading = { Badge(o.mainType.form, o.mainType.icon, o.mainType.tone(), size = 48.dp) }, trailing = { Chevron() }) }
            }
        }
        Text(stringResource(R.string.records_only), Modifier.padding(6.dp, 4.dp), style = Type.body, color = Tagalong.colors.onSurfaceVariant)
    }
}

data class EditCardUi(val id: Long? = null, val title: String = "", val subtitle: String = "", val drafts: List<Draft> = listOf(Draft.blank(RecordType.Contact)), val loaded: Boolean = false) {
    val good get() = drafts.isNotEmpty() && drafts.all { RecordCodec.problems(it).isEmpty() }
}

@HiltViewModel
class EditCardViewModel @Inject constructor(private val library: Library) : ViewModel() {
    val ui = MutableStateFlow(EditCardUi())
    fun open(id: Long?) { if (ui.value.loaded) return; viewModelScope.launch {
        val c = id?.let { library.cards.first().firstOrNull { c -> c.id == it } }
        ui.value = if (c == null) EditCardUi(loaded = true) else EditCardUi(c.id, c.title, c.subtitle, c.records.mapNotNull(RecordCodec::decode), true)
    } }
    fun change(f: (EditCardUi) -> EditCardUi) = ui.update(f)
    fun save(then: () -> Unit) { viewModelScope.launch {
        val u = ui.value; val main = u.drafts.first()
        library.saveCard(u.id, u.title.ifBlank { RecordCodec.summary(main) }, u.subtitle.ifBlank { if (u.title.isBlank()) main[FieldId.Organization] else RecordCodec.summary(main) }, u.drafts.map(RecordCodec::encode)); then()
    } }
    fun delete(then: () -> Unit) { viewModelScope.launch { ui.value.id?.let { library.deleteCard(it) }; then() } }
}

@Composable
fun EditCardRoute(id: Long?, vm: EditCardViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    LaunchedEffect(id) { vm.open(id) }
    EditCardScreen(ui, { nav.back() }, vm::change, { vm.save { nav.back() } }, { vm.delete { nav.back() } })
}

private val cardTypes = listOf(RecordType.Contact, RecordType.Link, RecordType.Wifi, RecordType.Text)

@Composable
fun EditCardScreen(ui: EditCardUi, onBack: () -> Unit = {}, onChange: ((EditCardUi) -> EditCardUi) -> Unit = {}, onSave: () -> Unit = {}, onDelete: () -> Unit = {}) {
    var deleting by rememberSaveable { mutableStateOf(false) }
    ToolScreen(
        stringResource(if (ui.id == null) R.string.card_new_card else R.string.edit_card), onBack, spacing = 8.dp, actions = { if (ui.id != null) RoundButton(D.drawable.ic_delete, stringResource(R.string.delete_card), { deleting = true }) },
        bottom = { BigButton(stringResource(D.string.save), onSave, Modifier.fillMaxWidth(), D.drawable.ic_save, enabled = ui.good) },
    ) {
        if (ui.id == null) ConnectedButtons(cardTypes.map { stringResource(it.look.label) }, cardTypes.indexOf(ui.drafts.firstOrNull()?.type), { i -> onChange { it.copy(drafts = listOf(Draft.blank(cardTypes[i]))) } })
        ui.drafts.forEachIndexed { i, d ->
            if (ui.drafts.size > 1) SectionTitle(stringResource(d.type.look.label), Modifier.padding(start = 4.dp, top = 8.dp))
            DraftForm(d, RecordCodec.problems(d), { n -> onChange { u -> u.copy(drafts = u.drafts.mapIndexed { j, o -> if (j == i) n else o }) } })
        }
        SectionTitle(stringResource(R.string.on_the_card), Modifier.padding(start = 4.dp, top = 10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Field(stringResource(R.string.card_title), ui.title, { v -> onChange { it.copy(title = v.take(60)) } }, shape = segmentShape(0, 2), placeholder = stringResource(R.string.fills_itself))
            Field(stringResource(R.string.card_subtitle), ui.subtitle, { v -> onChange { it.copy(subtitle = v.take(80)) } }, shape = segmentShape(1, 2), placeholder = stringResource(R.string.fills_itself))
        }
    }
    if (deleting) ConfirmDialog(stringResource(R.string.card_delete_title), stringResource(R.string.card_delete_text), stringResource(D.string.delete), { deleting = false; onDelete() }, { deleting = false }, danger = true)
}
