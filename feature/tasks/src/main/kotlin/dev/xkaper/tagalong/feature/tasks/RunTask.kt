package dev.xkaper.tagalong.feature.tasks

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.xkaper.tagalong.core.data.*
import dev.xkaper.tagalong.core.data.Library
import dev.xkaper.tagalong.core.designsystem.*
import dev.xkaper.tagalong.core.designsystem.R as D
import dev.xkaper.tagalong.core.system.*
import dev.xkaper.tagalong.core.tasks.*
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

@Module
@InstallIn(SingletonComponent::class)
object WebActionModule {
    @Provides fun webAction(queue: WebhookQueue) = WebAction { url, method, body -> queue.send(WebRequest(url.trim(), method, body.takeIf { method != "GET" && it.isNotEmpty() })).ok }
}

data class RunUi(
    val task: TaskDef? = null, val loaded: Boolean = false, val own: Boolean = true, val running: Boolean = false, val finished: Boolean = false,
    /** What happened, in order. */
    val log: List<Pair<Step.Action, StepOutcome?>> = emptyList(), val waiting: Int? = null, val routes: Map<SystemSwitch, ProviderKind> = emptyMap(), val saved: Boolean = false,
)

/** What to say about a step. Null means that it is still at work. */
val StepOutcome?.text: Int get() = when (this) {
    null -> R.string.o_working; StepOutcome.Done -> R.string.o_done; StepOutcome.OpenedPage -> R.string.o_opened; StepOutcome.Unconfirmed -> R.string.o_unconfirmed
    is StepOutcome.NeedsPermission -> R.string.o_permission; is StepOutcome.Failed -> R.string.o_failed
}

@HiltViewModel
class RunViewModel @Inject constructor(private val library: Library, private val control: SystemControl, private val permissions: Permissions, private val runs: TaskRuns) : ViewModel() {
    private val state = MutableStateFlow(RunUi())
    /** The run on this screen, and whether it was started here. One that a tag started goes on when the screen closes. */
    private val shown = MutableStateFlow<Long?>(null)
    private var startedHere = false
    val ui: StateFlow<RunUi> = combine(state, runs.current, shown) { s, run, id -> if (run == null || run.id != id) s else s.copy(running = run.running, finished = run.finished, log = run.log, waiting = run.waiting) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, RunUi())

    /**
     * Only a task made on this phone, unchanged and without "Ask before running", starts by itself.
     * After "live:" comes a task that a tag started without the app. It is shown, never started again.
     */
    fun open(source: String) { if (state.value.loaded) return; viewModelScope.launch {
        val live = source.startsWith("live:")
        val fromTag = live || source.startsWith("tap:") || source.trimStart().startsWith("{")
        val task = if (fromTag) TaskJson.decode(source.removePrefix("tap:").removePrefix("live:")) else library.task(source)
        val own = task != null && library.isOwnTask(task)
        if (live) shown.value = runs.current.value?.takeIf { it.task == task }?.id
        state.value = RunUi(task, true, own, routes = SystemSwitch.entries.associateWith { control.routeFor(it) })
        if (task != null && own && (!fromTag || (source.startsWith("tap:") && !task.askFirst))) run()
    } }

    fun run() {
        val task = state.value.task ?: return
        if (ui.value.running) return
        startedHere = true
        shown.value = runs.start(task)
    }
    private val isShown get() = runs.current.value?.id == shown.value
    fun stop() { if (isShown) runs.stop() }
    /** Leaving the screen stops only what was started on it. */
    fun leave() { if (startedHere) stop() }
    override fun onCleared() = leave()
    fun keep() { viewModelScope.launch { state.value.task?.let { library.saveTask(it) }; state.update { it.copy(own = true, saved = true) } } }
    fun permissionPage(need: Need) = permissions.request(need)
}

@Composable
fun RunTaskRoute(source: String, vm: RunViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    val context = LocalContext.current
    LaunchedEffect(source) { vm.open(source) }
    RunTaskScreen(ui, { vm.leave(); nav.back() }, vm::run, vm::stop, vm::keep) { runCatching { context.startActivity(vm.permissionPage(it)) } }
}

@Composable
fun RunTaskScreen(ui: RunUi, onBack: () -> Unit = {}, onRun: () -> Unit = {}, onStop: () -> Unit = {}, onKeep: () -> Unit = {}, onAllow: (Need) -> Unit = {}) {
    val context = LocalContext.current
    val t = ui.task
    ToolScreen(
        t?.name?.ifBlank { null } ?: stringResource(if (ui.loaded && t == null) R.string.cannot_run else R.string.a_task), onBack,
        subtitle = if (t == null) null else stringResource(when { ui.running -> R.string.running; ui.finished -> R.string.finished; !ui.own -> R.string.from_tag; else -> R.string.ready_to_run }),
        bottom = if (t == null) null else ({
            when {
                ui.running -> BigButton(stringResource(R.string.tasks_stop), onStop, Modifier.fillMaxWidth(), D.drawable.ic_stop, Tones.mint)
                ui.finished -> ButtonRow { BigButton(stringResource(D.string.done), onBack); BigButton(stringResource(R.string.run_again), onRun, icon = D.drawable.ic_restart_alt, tone = Tones.mint, corner = 24.dp) }
                else -> ButtonRow { BigButton(stringResource(R.string.run_now), onRun, icon = D.drawable.ic_play_arrow); BigButton(stringResource(D.string.cancel), onBack, tone = Tones.quiet, corner = 24.dp) }
            }
        }),
    ) {
        if (t == null) { if (ui.loaded) EmptyState(D.drawable.ic_warning, stringResource(R.string.unknown_task), stringResource(R.string.unknown_task_text), form = Form.Moment, tone = Tones.pink); return@ToolScreen }
        if (!ui.own && !ui.running && !ui.finished) Note(stringResource(R.string.stranger_text), title = stringResource(R.string.stranger), tone = Tones.yellow)
        if (ui.running || ui.finished) {
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(3.dp)) {
                ui.log.forEachIndexed { i, (a, o) ->
                    val spec = ActionRegistry[a.action] ?: return@forEachIndexed
                    val text = stringResource(o.text)
                    ItemRow(stringResource(spec.look.title), segmentShape(i, ui.log.size), subtitle = text, onClick = (o as? StepOutcome.NeedsPermission)?.let { { onAllow(it.need) } }, onClickLabel = stringResource(R.string.tasks_allow), leading = { Badge(Form.Everyday, spec.look.icon, Tones.mint) },
                        trailing = { when (o) { null -> Symbol(D.drawable.ic_hourglass_empty); StepOutcome.Done -> Symbol(D.drawable.ic_check, tint = Tagalong.colors.primary); StepOutcome.OpenedPage -> Symbol(D.drawable.ic_open_in_new); StepOutcome.Unconfirmed -> Symbol(D.drawable.ic_send); else -> Symbol(D.drawable.ic_warning, tint = Tagalong.colors.error) } })
                }
            }
            ui.waiting?.let { AnnouncedText(pluralStringResource(R.plurals.waiting, it, it), style = Type.body) }
            if (ui.finished && ui.log.isEmpty()) Text(stringResource(R.string.nothing_matched), style = Type.body)
        } else Plan(t.steps, ui.routes)
        if (!ui.own) PillButton(stringResource(R.string.keep_task), onKeep, icon = D.drawable.ic_save)
        if (ui.saved) AnnouncedText(stringResource(R.string.kept), style = Type.label)
    }
}

/** Every step with its settings, so nothing a stranger wrote stays hidden. */
@Composable
private fun Plan(steps: List<Step>, routes: Map<SystemSwitch, ProviderKind>) {
    val context = LocalContext.current
    val rows = TaskEditor.rows(steps)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        rows.forEachIndexed { i, row ->
            val m = Modifier.padding(start = (18 * row.depth).dp)
            val shape = segmentShape(i, rows.size)
            when (row) {
                is Row.OtherwiseRow -> ItemRow(stringResource(R.string.otherwise), shape, m, tone = Tones.yellow, leading = { RowIcon(D.drawable.ic_compare_arrows) })
                is Row.StepRow -> when (val s = row.step) {
                    is Step.Action -> ActionRegistry[s.action]?.let { spec -> ItemRow(stringResource(spec.look.title), shape, m, subtitle = listOf(describe(context, s), routeText(spec, routes)).filter { it.isNotEmpty() }.joinToString(" · "), leading = { Badge(Form.Everyday, spec.look.icon, Tones.mint) }) }
                    is Step.If -> ItemRow(conditionText(context, s.condition), shape, m, tone = Tones.yellow, leading = { RowIcon(D.drawable.ic_timer) })
                    is Step.Repeat -> ItemRow(pluralStringResource(R.plurals.repeat_times, s.times, s.times), shape, m, tone = Tones.yellow, leading = { RowIcon(D.drawable.ic_repeat) })
                    is Step.Wait -> ItemRow(stringResource(R.string.l_wait), shape, m, subtitle = pluralStringResource(R.plurals.seconds, s.seconds, s.seconds), leading = { RowIcon(D.drawable.ic_hourglass_empty) })
                }
            }
        }
    }
}
