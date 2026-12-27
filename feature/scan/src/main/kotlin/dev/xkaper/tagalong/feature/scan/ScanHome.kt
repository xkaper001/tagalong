package dev.xkaper.tagalong.feature.scan

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.xkaper.tagalong.core.data.*
import dev.xkaper.tagalong.core.designsystem.*
import dev.xkaper.tagalong.core.designsystem.R as D
import dev.xkaper.tagalong.core.ndef.RecordType
import dev.xkaper.tagalong.core.nfc.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LastScan(val historyId: Long, val name: String, val type: RecordType?, val at: Long)
data class ScanUi(val mode: ScanMode = ScanMode.Read, val last: LastScan? = null, val nfc: NfcStatus = NfcStatus.On, val streak: Int = 0)

@HiltViewModel
class ScanViewModel @Inject constructor(private val settings: SettingsStore, library: Library, nfc: NfcController, private val desk: ScanDesk, private val bench: TagWorkbench) : ViewModel() {
    val ui: StateFlow<ScanUi> = combine(settings.settings, library.lastRead, nfc.status, desk.streak) { s, last, status, streak ->
        ScanUi(s.scanMode, last?.let { LastScan(it.id, it.name, it.mainType, it.at) }, status, streak)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ScanUi())

    fun pick(mode: ScanMode) { desk.streak.value = 0; viewModelScope.launch { settings.update { it.copy(scanMode = mode) } } }
    fun scan() = bench.start(desk.readJob())
}

@Composable
fun ScanRoute(vm: ScanViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    ScanScreen(ui, vm::pick, { vm.scan(); nav.open(Route.Touch) }, { nav.open(Route.Tag(historyId = it)) }, { nav.open(Route.Card) }, { nav.open(Route.Settings) })
}

@Composable
fun ScanScreen(ui: ScanUi, onMode: (ScanMode) -> Unit = {}, onScan: () -> Unit = {}, onLast: (Long) -> Unit = {}, onCard: () -> Unit = {}, onSettings: () -> Unit = {}) {
    Screen(spacing = 12.dp, top = {
        HomeRow {
            PillButton(stringResource(R.string.my_card), onCard, icon = D.drawable.ic_credit_card)
            RoundButton(D.drawable.ic_settings, stringResource(D.string.settings), onSettings)
        }
    }) {
        val ready = ui.nfc == NfcStatus.On
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                Headline(stringResource(when (ui.nfc) { NfcStatus.On -> R.string.tap_a_tag; NfcStatus.Off -> R.string.scan_nfc_is_off; NfcStatus.Missing -> R.string.no_nfc }), Modifier.padding(start = 4.dp), size = 68.sp)
                // Above the drawing, so the bar never covers the one button that helps.
                if (ui.nfc == NfcStatus.Off) { Spacer(Modifier.height(12.dp)); NfcOffNote(); Spacer(Modifier.height(8.dp)) }
                Box(Modifier.fillMaxWidth().padding(top = 4.dp), Alignment.Center) { ScanButton(ready, onScan) }
            }
            if (ready) Badge(Form.Moment, D.drawable.ic_nfc, Tones.pink, Modifier.align(Alignment.TopEnd).padding(top = 112.dp, end = 8.dp), size = 66.dp, iconSize = 28.dp)
        }
        when (ui.nfc) {
            NfcStatus.Off -> Unit
            NfcStatus.Missing -> Note(stringResource(R.string.no_nfc_text))
            NfcStatus.On -> {
                ConnectedButtons(listOf(stringResource(R.string.mode_read), stringResource(R.string.mode_save), stringResource(R.string.mode_many)), ui.mode.ordinal, { onMode(ScanMode.entries[it]) })
                if (ui.mode == ScanMode.Many) Note(if (ui.streak == 0) stringResource(R.string.many_hint) else pluralStringResource(R.plurals.many_saved, ui.streak, ui.streak))
            }
        }
        if (ui.last != null) ItemRow(
            ui.last.name, androidx.compose.foundation.shape.RoundedCornerShape(30.dp), tone = Tones.yellow, onClick = { onLast(ui.last.historyId) },
            subtitle = stringResource(R.string.last_scan, shortTimeText(ui.last.at)), leading = { Badge(ui.last.type.form, ui.last.type.icon, Tones.onYellow, size = 44.dp) },
            trailing = { Symbol(D.drawable.ic_arrow_forward, Modifier.size(24.dp)) }, subtitleFirst = true,
        )
    }
}

@Composable
internal fun NfcOffNote() {
    val context = LocalContext.current
    Note(stringResource(R.string.nfc_off_text)) {
        PillButton(stringResource(R.string.turn_on_nfc), {
            val action = if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_NFC else Settings.ACTION_NFC_SETTINGS
            runCatching { context.startActivity(Intent(action)) }.onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) } }
        }, Modifier.padding(top = 12.dp), D.drawable.ic_nfc, Tones.primary)
    }
}

/** Hero moment one: the shape behind the button keeps changing. */
@Composable
private fun ScanButton(ready: Boolean, onScan: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val size by androidx.compose.animation.core.animateFloatAsState(if (pressed) 0.93f else 1f, Tagalong.motion.fastSpatialSpec(), label = "press")
    val label = stringResource(D.string.scan_a_tag)
    BoxWithConstraints(Modifier.fillMaxWidth(), Alignment.Center) {
        val outer = minOf(maxWidth, 312.dp)
        FormBox(Form.Waiting, Tagalong.colors.surfaceContainerHigh, Modifier.size(outer)) {
            MorphingBox(listOf(Form.Everyday, Form.Expert, Form.Moment, Form.Rounded), if (ready) Tagalong.colors.primaryContainer else Tagalong.colors.surfaceContainer, Modifier.size(outer * 0.83f), running = ready) {
                Box(
                    Modifier.scale(size).size(outer * 0.55f).clickable(source, null, enabled = ready, onClick = onScan)
                        .clearAndSetSemantics { contentDescription = label; role = Role.Button; if (ready) onClick { onScan(); true } },
                ) {
                    val tone = if (ready) Tones.primary else Tones.quiet
                    FormBox(Form.Rounded, tone.container, Modifier.fillMaxSize()) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FormBox(Form.Everyday, androidx.compose.ui.graphics.Color.Transparent, Modifier.size(outer * 0.22f)) {
                                Box(Modifier.fillMaxSize().then(Modifier), Alignment.Center) {
                                    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) { drawCircle(tone.content) }
                                    Symbol(D.drawable.ic_waves, Modifier.size(outer * 0.15f), tint = tone.container)
                                }
                            }
                            FitText(stringResource(R.string.scan), Type.section, Modifier.padding(horizontal = 12.dp), tone.content)
                        }
                    }
                }
            }
        }
    }
}
