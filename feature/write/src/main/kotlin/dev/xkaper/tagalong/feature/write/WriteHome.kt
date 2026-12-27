package dev.xkaper.tagalong.feature.write

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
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
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import javax.inject.Inject

data class WriteUi(val query: String = "", val waiting: Int = 0)

@HiltViewModel
class WriteViewModel @Inject constructor(private val desk: ScanDesk) : ViewModel() {
    private val query = MutableStateFlow("")
    val ui: StateFlow<WriteUi> = combine(query, desk.build) { q, b -> WriteUi(q, b.drafts.size) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), WriteUi())
    fun search(text: String) { query.value = text }
}

@Composable
fun WriteRoute(vm: WriteViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    WriteScreen(ui, vm::search, { nav.open(Route.Compose(it)) }, { nav.open(Route.Compose()) }, { nav.open(Route.WriteMany) }, { nav.open(Route.Settings) })
}

private val groupTitles = mapOf(RecordGroup.Say to R.string.group_say, RecordGroup.Go to R.string.group_go, RecordGroup.Share to R.string.group_share, RecordGroup.Connect to R.string.group_connect)

@Composable
fun WriteScreen(ui: WriteUi, onSearch: (String) -> Unit = {}, onType: (RecordType) -> Unit = {}, onContinue: () -> Unit = {}, onMany: () -> Unit = {}, onSettings: () -> Unit = {}) {
    val resources = LocalResources.current
    Screen(spacing = 12.dp, top = {
        HomeRow {
            RoundButton(D.drawable.ic_history, stringResource(R.string.batches), onMany)
            RoundButton(D.drawable.ic_settings, stringResource(D.string.settings), onSettings)
        }
    }) {
        Headline(stringResource(R.string.what_goes_on_it), Modifier.padding(horizontal = 4.dp), size = 46.sp)
        if (ui.waiting > 0) ItemRow(androidx.compose.ui.res.pluralStringResource(R.plurals.tag_in_progress, ui.waiting, ui.waiting), RoundedCornerShape(28.dp), subtitle = stringResource(R.string.keep_building), tone = Tones.yellow, onClick = onContinue,
            leading = { Badge(Form.Featured, D.drawable.ic_edit_square, Tones.onYellow) }, trailing = { Chevron() })
        SearchField(ui.query, onSearch, stringResource(R.string.search_types, RecordType.entries.size))
        if (ui.query.isBlank()) {
            FeaturedTiles(onType)
            groupTitles.forEach { (group, title) ->
                SectionTitle(stringResource(title), Modifier.padding(start = 4.dp, top = 10.dp))
                TypeGrid(RecordType.entries.filter { it.group == group }, onType)
            }
        } else {
            val found = RecordType.entries.filter { t -> listOf(t.look.label, t.look.hint).any { resources.getString(it).contains(ui.query.trim(), ignoreCase = true) } }
            if (found.isEmpty()) EmptyState(D.drawable.ic_search, stringResource(R.string.no_types), stringResource(R.string.no_types_text), form = Form.Inspect)
            else Segments(found) { t, shape -> ItemRow(stringResource(t.look.label), shape, subtitle = stringResource(t.look.hint), onClick = { onType(t) }, leading = { Badge(t.form, t.icon, t.tone()) }) }
        }
    }
}

@Composable
private fun FeaturedTiles(onType: (RecordType) -> Unit) {
    val large = LocalDensity.current.fontScale > 1.3f
    @Composable fun Link(modifier: Modifier) = Card(modifier, Tones.green, RoundedCornerShape(36.dp), { onType(RecordType.Link) }) {
        Box(Modifier.fillMaxWidth().heightIn(min = 236.dp)) {
            FormBox(Form.Featured, Tagalong.extra.barMint, Modifier.align(Alignment.TopEnd).offset(28.dp, (-28).dp).size(150.dp)) { Symbol(D.drawable.ic_link, Modifier.size(66.dp), tint = Tagalong.extra.codeBackground) }
            Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                FitText(stringResource(RecordType.Link.look.label), Type.headline(38.sp))
                Text(stringResource(RecordType.Link.look.hint), style = Type.label)
            }
        }
    }
    @Composable fun Wifi(modifier: Modifier) = Card(modifier, Tones.yellow, RoundedCornerShape(48.dp), { onType(RecordType.Wifi) }) {
        Row(Modifier.fillMaxWidth().heightIn(min = 114.dp).padding(horizontal = 18.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Symbol(D.drawable.ic_wifi, Modifier.size(40.dp)); FitText(stringResource(RecordType.Wifi.look.label), Type.cardTitle, Modifier.weight(1f))
        }
    }
    @Composable fun Contact(modifier: Modifier) = Card(modifier, Tones.pink, RoundedCornerShape(28.dp), { onType(RecordType.Contact) }) {
        Column(Modifier.fillMaxWidth().heightIn(min = 114.dp).padding(18.dp), Arrangement.SpaceBetween) { Symbol(D.drawable.ic_id_card, Modifier.size(32.dp)); Spacer(Modifier.height(16.dp)); FitText(stringResource(RecordType.Contact.look.label), Type.cardTitle) }
    }
    if (large) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Link(Modifier.fillMaxWidth()); Wifi(Modifier.fillMaxWidth()); Contact(Modifier.fillMaxWidth()) }
    else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Link(Modifier.weight(1.25f))
        Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) { Wifi(Modifier.fillMaxWidth()); Contact(Modifier.fillMaxWidth()) }
    }
}

/** Four in a row, fewer when text is large. */
@Composable
private fun TypeGrid(types: List<RecordType>, onType: (RecordType) -> Unit) {
    val columns = when { LocalDensity.current.fontScale > 1.6f -> 2; LocalDensity.current.fontScale > 1.2f -> 3; else -> 4 }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        types.chunked(columns).forEach { row ->
            Row {
                row.forEach { t ->
                    // In this grid every type of a group shares one color, as in the picture.
                    val tone = when (t.group) { RecordGroup.Say, RecordGroup.Featured -> Tones.mint; RecordGroup.Go -> Tones.yellow; RecordGroup.Share -> Tones.pink; RecordGroup.Connect -> Tones.green }
                    val form = when (t.group) { RecordGroup.Say, RecordGroup.Featured -> Form.Everyday; RecordGroup.Go -> Form.Protect; RecordGroup.Share -> Form.Inspect; RecordGroup.Connect -> Form.Expert }
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button) { onType(t) }.semantics(mergeDescendants = true) {}.padding(vertical = 4.dp, horizontal = 2.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                        Badge(form, t.icon, tone, size = 60.dp, iconSize = 28.dp)
                        Text(stringResource(t.look.label), style = Type.small.copy(fontWeight = Type.label.fontWeight, fontFamily = Type.label.fontFamily), textAlign = TextAlign.Center, color = Tagalong.colors.onSurface)
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
