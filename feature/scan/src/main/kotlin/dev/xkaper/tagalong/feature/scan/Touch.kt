package dev.xkaper.tagalong.feature.scan

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.xkaper.tagalong.core.chips.ChipModel
import dev.xkaper.tagalong.core.chips.TagPassword
import dev.xkaper.tagalong.core.data.*
import dev.xkaper.tagalong.core.designsystem.*
import dev.xkaper.tagalong.core.designsystem.R as D
import dev.xkaper.tagalong.core.ndef.RecordType
import dev.xkaper.tagalong.core.nfc.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Where the antenna is, in words. */
enum class SpotHint { Camera, Middle, Bottom, Unknown }

sealed interface TouchUi {
    data object Nothing : TouchUi
    data class Waiting(val kind: JobKind, val records: Int, val spot: SpotHint, val nfc: NfcStatus) : TouchUi
    data class Working(val kind: JobKind, val progress: TagProgress?, val chip: ChipModel?) : TouchUi
    data class Lost(val kind: JobKind, val half: Boolean, val record: Int, val of: Int, val spot: SpotHint) : TouchUi
    data class Trouble(val kind: JobKind, val problem: Problem, val half: Boolean, val detail: Int) : TouchUi
    data class Success(val kind: JobKind, val records: Int, val bytes: Int, val checked: Boolean, val canLock: Boolean) : TouchUi
}


/** Jobs whose own screen shows the result. Touch steps aside when they finish. */
val quietKinds = setOf(JobKind.Copy, JobKind.Batch, JobKind.Counter, JobKind.Inspect, JobKind.Console, JobKind.Antenna, JobKind.Keys, JobKind.Transit)

private fun spot(s: AppSettings, phone: AntennaSpot?): SpotHint {
    val y = s.antennaY ?: phone?.y ?: return SpotHint.Unknown
    return when { y < 0.36f -> SpotHint.Camera; y < 0.68f -> SpotHint.Middle; else -> SpotHint.Bottom }
}

@HiltViewModel
class TouchViewModel @Inject constructor(private val bench: TagWorkbench, private val desk: ScanDesk, nfc: NfcController, settings: SettingsStore) : ViewModel() {
    private val phoneSpot = nfc.antennaSpot()

    val ui: StateFlow<TouchUi> = combine(bench.state, nfc.status, settings.settings) { state, status, s -> map(state, status, spot(s, phoneSpot)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), map(bench.state.value, nfc.status.value, spot(AppSettings(), phoneSpot)))

    private var lastChip: ChipModel? = null
    private fun map(state: BenchState, status: NfcStatus, spot: SpotHint): TouchUi = when (state) {
        BenchState.Idle -> TouchUi.Nothing
        is BenchState.Waiting -> TouchUi.Waiting(state.job.kind, state.job.recordCount, spot, status)
        is BenchState.Working -> {
            when (val p = state.progress) { null -> lastChip = null; is TagProgress.Found -> lastChip = p.chip; is TagProgress.ReadingRecord -> lastChip = p.chip; else -> Unit }
            TouchUi.Working(state.job.kind, state.progress, lastChip)
        }
        is BenchState.Interrupted -> (state.progress as? TagProgress.ReadingRecord).let { TouchUi.Lost(state.job.kind, state.mayHaveChanged, it?.record ?: 0, it?.of ?: 0, spot) }
        is BenchState.Failed -> TouchUi.Trouble(state.job.kind, state.problem, state.mayHaveChanged, state.detail)
        is BenchState.Done -> if (state.job.kind == JobKind.Read || state.job.kind in quietKinds) TouchUi.Nothing else (state.result as? WriteReport).let { TouchUi.Success(state.job.kind, it?.records ?: 0, it?.bytes ?: 0, it?.checked == true, state.job.kind == JobKind.Write && it?.locked != true) }
    }

    fun retry() = bench.retry()
    fun cancel() { desk.typedPassword = null; bench.cancel() }
    fun usePassword(text: String) { desk.typedPassword = TagPassword.parse(text) ?: return; bench.retry() }
}

/** The screen steps aside by itself: after a read the app shows the tag, after quiet jobs the screen that asked. */
@Composable
fun TouchRoute(vm: TouchViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    androidx.activity.compose.BackHandler { vm.cancel(); nav.back() }
    TouchScreen(ui, { vm.cancel(); nav.back() }, vm::retry, vm::usePassword, { vm.cancel(); nav.replace(Route.Protect(1)) })
}

/** Haptics and sound for every finished job, wherever it runs. */
@Composable
fun TagFeedback(bench: TagWorkbench, settings: SettingsStore) {
    val haptics = LocalHaptics.current
    val audio = LocalContext.current.getSystemService(AudioManager::class.java)
    LaunchedEffect(bench, haptics) {
        bench.state.collect { state ->
            // The antenna finder keeps going and has its own signals.
            if ((state as? BenchState.Done)?.job?.kind == JobKind.Antenna || (state as? BenchState.Interrupted)?.job?.kind == JobKind.Antenna || (state as? BenchState.Failed)?.job?.kind == JobKind.Antenna) return@collect
            val good = when (state) { is BenchState.Done -> true; is BenchState.Interrupted, is BenchState.Failed -> false; else -> return@collect }
            val s = settings.now()
            if (good) haptics.success() else haptics.failure()
            if (s.sound && audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) runCatching {
                val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70)
                tone.startTone(if (good) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_NACK, 200)
                kotlinx.coroutines.delay(350)
                tone.release()
            }
        }
    }
}

@Composable
fun TouchScreen(ui: TouchUi, onCancel: () -> Unit = {}, onRetry: () -> Unit = {}, onPassword: (String) -> Unit = {}, onLock: () -> Unit = {}) {
    when (ui) {
        TouchUi.Nothing -> Box(Modifier.fillMaxSize().background(Tagalong.extra.deep))
        is TouchUi.Waiting -> if (ui.kind == JobKind.Read) ReadingFrame(ui.nfc, null, null, onCancel) else WaitingToWrite(ui, onCancel)
        is TouchUi.Working -> if (ui.kind == JobKind.Read || ui.kind in quietKinds) ReadingFrame(NfcStatus.On, ui, ui.chip, onCancel) else WritingFrame(ui, onCancel)
        is TouchUi.Lost -> LostScreen(ui, onCancel, onRetry)
        is TouchUi.Trouble -> TroubleScreen(ui, onCancel, onRetry, onPassword)
        is TouchUi.Success -> SuccessScreen(ui, onCancel, onRetry, onLock)
    }
}

@Composable
private fun ReadingFrame(nfc: NfcStatus, work: TouchUi.Working?, chip: ChipModel?, onCancel: () -> Unit) {
    val x = Tagalong.extra
    val button = Tone(x.deepButton, x.onBar)
    val progress = work?.progress
    Screen(
        background = x.deep, contentColor = x.onBar, spacing = 14.dp, top = { TopRow(onCancel, title = stringResource(if (work == null) R.string.ready else R.string.reading), tone = button) },
        bottom = { BigButton(stringResource(R.string.scan_stop), onCancel, Modifier.fillMaxWidth(), D.drawable.ic_close, button) },
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth(), Alignment.Center) {
            val w = minOf(maxWidth + 24.dp, 430.dp)
            FormBox(Form.Waiting, x.deepShape, Modifier.requiredSize(w)) {
                val big = Tones.pink
                MorphingBox(listOf(Form.Moment, Form.Everyday, Form.Waiting, Form.Featured), big.container, Modifier.size(w * 0.73f), running = true) { Symbol(D.drawable.ic_nfc, Modifier.size(w * 0.28f), tint = big.content) }
            }
        }
        Headline(stringResource(if (work == null) R.string.touch_the_tag else R.string.hold_still).replace('\n', ' '), size = 52.sp, color = x.onBar)
        val text = when {
            work == null -> stringResource(R.string.wait_read)
            progress is TagProgress.ReadingRecord && progress.of > 0 -> stringResource(R.string.reading_record, progress.chip.label, progress.record, progress.of)
            chip == null || chip == ChipModel.Unknown -> stringResource(R.string.chip_unknown)
            else -> stringResource(R.string.reading_tag, chip.label)
        }
        AnnouncedText(text, color = x.onBarQuiet)
        if (work == null && nfc != NfcStatus.On) NfcOffNote()
        if (work != null) WavyBar(when (progress) { is TagProgress.ReadingRecord -> progress.fraction; is TagProgress.Writing -> progress.fraction; TagProgress.Checking -> 0.95f; else -> 0.05f }, color = x.barMint, track = x.deepButton, moving = true)
    }
}

@Composable
private fun spotText(s: SpotHint) = stringResource(when (s) { SpotHint.Camera -> R.string.near_camera; SpotHint.Middle -> R.string.spot_middle; SpotHint.Bottom -> R.string.spot_bottom; SpotHint.Unknown -> R.string.spot_unknown })

@Composable
private fun WaitingToWrite(ui: TouchUi.Waiting, onCancel: () -> Unit) {
    val y = Tones.yellow
    val soft = Tone(lerp(y.container, Color.White, 0.45f), y.content)
    Screen(
        background = y.container, contentColor = y.content, spacing = 12.dp, top = { TopRow(onCancel, title = stringResource(if (ui.kind == JobKind.Write || ui.kind == JobKind.MirrorLink) R.string.ready_to_write else R.string.ready), tone = soft) },
        bottom = { BigButton(stringResource(D.string.cancel), onCancel, Modifier.fillMaxWidth(), D.drawable.ic_close, soft) },
    ) {
        PhoneAndTag()
        Headline(stringResource(R.string.touch_the_tag), size = 58.sp, color = y.content)
        val what = when (ui.kind) {
            JobKind.Write -> if (ui.records > 0) pluralStringResource(R.plurals.records_waiting, ui.records, ui.records) else ""
            JobKind.Erase -> stringResource(R.string.job_erase); JobKind.Format -> stringResource(R.string.job_format); JobKind.Wipe -> stringResource(R.string.job_wipe)
            JobKind.Restore -> stringResource(R.string.job_restore); JobKind.EditBytes -> stringResource(R.string.job_edit); JobKind.SetPassword -> stringResource(R.string.job_password)
            JobKind.RemovePassword -> stringResource(R.string.job_unpassword); JobKind.Lock -> stringResource(R.string.job_lock); JobKind.MirrorLink -> stringResource(R.string.job_link)
            else -> ""
        }
        AnnouncedText((what + " " + stringResource(R.string.use_the_back, spotText(ui.spot))).trim())
        if (ui.nfc != NfcStatus.On) NfcOffNote()
    }
}

/** A drawn phone leaning on a tag, as in the picture. */
@Composable
private fun PhoneAndTag() {
    val y = Tones.yellow
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp), Alignment.Center) {
        val w = minOf(maxWidth, 370.dp)
        Box(Modifier.size(w, w * 1.05f)) {
            FormBox(Form.Everyday, Tagalong.extra.secondaryStrong, Modifier.align(Alignment.BottomEnd).offset(x = w * 0.12f).size(w * 0.68f, w * 0.68f))
            FormBox(Form.Everyday, Tagalong.extra.bar, Modifier.align(Alignment.BottomEnd).offset(x = w * 0.05f, y = -w * 0.08f).size(w * 0.52f)) { Symbol(D.drawable.ic_nfc, Modifier.size(w * 0.24f), tint = Tagalong.extra.barMint) }
            Box(Modifier.align(Alignment.TopStart).offset(x = w * 0.09f, y = w * 0.05f).rotate(-14f).size(w * 0.46f, w * 0.88f).background(y.content, RoundedCornerShape(w * 0.12f))) {
                Column(Modifier.padding(w * 0.05f).background(lerp(y.content, y.container, 0.16f), RoundedCornerShape(w * 0.09f)).padding(w * 0.035f), Arrangement.spacedBy(w * 0.025f)) {
                    repeat(2) { Box(Modifier.size(w * 0.11f).background(y.container, CircleShape)) }
                }
            }
        }
    }
}

@Composable
private fun WritingFrame(ui: TouchUi.Working, onCancel: () -> Unit) {
    val y = Tones.yellow
    val soft = Tone(lerp(y.container, Color.White, 0.45f), y.content)
    Screen(background = y.container, contentColor = y.content, spacing = 14.dp, top = { TopRow(onCancel, title = stringResource(if (ui.kind == JobKind.Write) R.string.scan_writing else R.string.ready), tone = soft) }) {
        PhoneAndTag()
        Headline(stringResource(R.string.hold_still), size = 58.sp, color = y.content)
        AnnouncedText(stringResource(when (ui.progress) { TagProgress.Checking -> R.string.checking_now; is TagProgress.Writing -> if (ui.kind == JobKind.Write) R.string.writing_now else R.string.working_now; else -> R.string.working_now }))
        WavyBar(when (val p = ui.progress) { is TagProgress.Writing -> p.fraction * 0.9f; TagProgress.Checking -> 0.95f; else -> 0.05f }, color = y.content, track = lerp(Tagalong.extra.secondaryStrong, Color.Black, 0.16f), moving = true)
    }
}

@Composable
private fun LostScreen(ui: TouchUi.Lost, onCancel: () -> Unit, onRetry: () -> Unit) {
    val e = Tones.dangerSoft
    val soft = Tone(lerp(e.container, Tagalong.colors.error, 0.12f), e.content)
    Screen(
        background = e.container, contentColor = e.content, spacing = 14.dp, top = { TopRow(onCancel, tone = soft) },
        bottom = { BigButton(stringResource(if (ui.half) R.string.finish_writing else R.string.try_again), onRetry, Modifier.fillMaxWidth(), D.drawable.ic_contactless, Tones.danger) },
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
            val w = minOf(maxWidth, 370.dp)
            Box(Modifier.fillMaxWidth().height(w * 0.72f)) {
                val d = Tones.danger
                FormBox(Form.Protect, d.container, Modifier.offset(x = w * 0.04f, y = w * 0.06f).size(w * 0.48f), rotation = -14f) { Symbol(D.drawable.ic_nfc, Modifier.size(w * 0.21f).rotate(-14f), tint = d.content) }
                FormBox(Form.Moment, e.content, Modifier.align(Alignment.TopEnd).offset(x = -w * 0.02f, y = w * 0.36f).size(w * 0.33f)) { Symbol(D.drawable.ic_close, Modifier.size(w * 0.15f).rotate(17f), tint = e.container) }
            }
        }
        Headline(stringResource(if (ui.half) R.string.half_written else R.string.slipped), size = 52.sp, color = e.content)
        AnnouncedText(
            when {
                ui.half -> stringResource(R.string.half_written_text)
                ui.kind != JobKind.Read && ui.kind !in quietKinds -> stringResource(R.string.slipped_unchanged)
                ui.of > 0 -> stringResource(R.string.slipped_record, ui.record, ui.of)
                else -> stringResource(R.string.slipped_read)
            }, urgent = true,
        )
        Note(
            stringResource(if (ui.spot == SpotHint.Unknown) R.string.antenna_text_unknown else R.string.antenna_text), tone = Tone(lerp(e.container, Tagalong.extra.row, 0.5f), e.content),
            title = if (ui.spot == SpotHint.Unknown) stringResource(R.string.antenna_title_unknown) else stringResource(R.string.antenna_title, spotText(ui.spot)),
        )
    }
}

@Composable
private fun TroubleScreen(ui: TouchUi.Trouble, onCancel: () -> Unit, onRetry: () -> Unit, onPassword: (String) -> Unit) {
    val e = Tones.dangerSoft
    val soft = Tone(lerp(e.container, Tagalong.colors.error, 0.12f), e.content)
    val asksPassword = ui.problem == Problem.PasswordNeeded || ui.problem == Problem.WrongPassword
    var typed by rememberSaveable { mutableStateOf("") }
    val valid = TagPassword.parse(typed) != null
    val (title, text) = when (ui.problem) {
        Problem.TooLarge -> R.string.p_too_large to R.string.p_too_large_text
        Problem.Locked -> R.string.p_locked to R.string.p_locked_text
        Problem.PasswordNeeded -> R.string.scan_p_password to R.string.p_password_text
        Problem.WrongPassword -> R.string.p_wrong to R.string.p_wrong_text
        Problem.Unsupported -> R.string.p_unsupported to R.string.p_unsupported_text
        Problem.SetupLocked -> R.string.p_setup_locked to R.string.p_setup_locked_text
        Problem.DifferentChip -> R.string.p_different to R.string.p_different_text
        Problem.CheckFailed -> R.string.p_check to R.string.p_check_text
        Problem.NoKey -> R.string.p_no_key to R.string.p_no_key_text
        Problem.Refused -> R.string.p_refused to if (ui.half) R.string.p_refused_changed else R.string.p_refused_text
        Problem.NothingToRead -> R.string.p_nothing to R.string.p_nothing_text
        Problem.NotLocked -> R.string.p_not_locked to R.string.p_not_locked_text
        Problem.CopyFailed -> R.string.p_copy to R.string.p_copy_text
    }
    Screen(
        background = e.container, contentColor = e.content, spacing = 14.dp, top = { TopRow(onCancel, tone = soft) },
        bottom = {
            if (asksPassword) BigButton(stringResource(R.string.use_password), { onPassword(typed) }, Modifier.fillMaxWidth(), D.drawable.ic_password, Tones.danger, enabled = valid)
            else BigButton(stringResource(R.string.try_again), onRetry, Modifier.fillMaxWidth(), D.drawable.ic_contactless, Tones.danger)
        },
    ) {
        val d = Tones.danger
        Box(Modifier.fillMaxWidth().padding(vertical = if (asksPassword) 4.dp else 28.dp), Alignment.Center) {
            Badge(if (asksPassword) Form.Protect else Form.Moment, when (ui.problem) { Problem.Locked, Problem.SetupLocked -> D.drawable.ic_lock; Problem.PasswordNeeded, Problem.WrongPassword -> D.drawable.ic_password; Problem.TooLarge -> D.drawable.ic_data_usage; else -> D.drawable.ic_warning }, d, size = if (asksPassword) 130.dp else 200.dp, iconSize = if (asksPassword) 54.dp else 80.dp)
        }
        Headline(stringResource(title), size = 46.sp, color = e.content)
        AnnouncedText(if (ui.problem == Problem.TooLarge) stringResource(text, ui.detail) else stringResource(text), urgent = true)
        if (asksPassword) Field(stringResource(R.string.password_label), typed, { typed = it.take(8) }, secret = true, problem = if (typed.isNotEmpty() && !valid) stringResource(R.string.scan_password_format) else null)
    }
}

/** Hero moment two. */
@Composable
private fun SuccessScreen(ui: TouchUi.Success, onDone: () -> Unit, onAnother: () -> Unit, onLock: () -> Unit) {
    val x = Tagalong.extra
    val mint = Tone(x.barMint, x.codeBackground)
    val soft = Tone(x.primaryStrong, x.codeBackground)
    val records = pluralStringResource(D.plurals.records, ui.records, ui.records)
    val bytes = pluralStringResource(D.plurals.bytes, ui.bytes, ui.bytes)
    val (title, text) = when (ui.kind) {
        JobKind.Write -> stringResource(R.string.written) to stringResource(if (ui.checked) R.string.written_checked else R.string.written_unchecked, records, bytes)
        JobKind.Erase -> stringResource(R.string.ok_erased) to stringResource(R.string.ok_erased_text)
        JobKind.Format -> stringResource(R.string.ok_formatted) to stringResource(R.string.ok_formatted_text)
        JobKind.Wipe -> stringResource(R.string.ok_wiped) to stringResource(R.string.ok_wiped_text)
        JobKind.Restore -> stringResource(R.string.ok_restored) to stringResource(R.string.ok_restored_text)
        JobKind.EditBytes -> stringResource(R.string.ok_edited) to stringResource(R.string.ok_edited_text)
        JobKind.SetPassword -> stringResource(R.string.ok_password) to stringResource(R.string.ok_password_text)
        JobKind.RemovePassword -> stringResource(R.string.ok_unpassword) to stringResource(R.string.ok_unpassword_text)
        JobKind.Lock -> stringResource(R.string.ok_locked) to stringResource(R.string.ok_locked_text)
        JobKind.MirrorLink -> stringResource(R.string.ok_link) to stringResource(R.string.ok_link_text)
        else -> stringResource(R.string.ok_done) to ""
    }
    Screen(
        background = mint.container, contentColor = mint.content, spacing = 12.dp, top = { TopRow(onDone, tone = soft) },
        bottom = {
            if (ui.kind == JobKind.Write) ButtonRow {
                BigButton(stringResource(R.string.write_another), onAnother, icon = D.drawable.ic_layers, tone = soft)
                if (ui.canLock) BigButton(stringResource(R.string.scan_lock_it), onLock, icon = D.drawable.ic_lock, tone = soft, corner = 24.dp)
            }
            BigButton(stringResource(D.string.done), onDone, Modifier.fillMaxWidth(), tone = Tones.green)
        },
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp), Alignment.Center) {
            val w = minOf(maxWidth, 370.dp)
            Box(Modifier.size(w, w * 0.98f)) {
                FormBox(Form.Protect, x.bar, Modifier.align(Alignment.TopEnd).offset(x = w * 0.16f).size(w * 0.44f))
                FormBox(Form.Featured, Tones.yellow.container, Modifier.align(Alignment.BottomStart).offset(x = -w * 0.18f, y = -w * 0.08f).size(w * 0.56f))
                val pink = Tones.pink
                MorphingBox(listOf(Form.Moment, Form.Waiting, Form.Everyday, Form.Featured), pink.container, Modifier.align(Alignment.Center).size(w * 0.76f)) { Symbol(D.drawable.ic_check, Modifier.size(w * 0.44f), tint = pink.content) }
            }
        }
        Headline(title, size = 68.sp, color = mint.content, maxLines = 1)
        AnnouncedText(text)
    }
}
