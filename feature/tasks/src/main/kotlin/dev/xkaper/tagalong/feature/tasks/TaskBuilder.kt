package dev.xkaper.tagalong.feature.tasks

import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.xkaper.tagalong.core.data.*
import dev.xkaper.tagalong.core.data.Library
import dev.xkaper.tagalong.core.designsystem.*
import dev.xkaper.tagalong.core.designsystem.R as D
import dev.xkaper.tagalong.core.ndef.*
import dev.xkaper.tagalong.core.nfc.*
import dev.xkaper.tagalong.core.system.*
import dev.xkaper.tagalong.core.tasks.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class BuilderUi(
    val task: TaskDef = TaskDef("", ""), val livesOn: String? = null, val routes: Map<SystemSwitch, ProviderKind> = emptyMap(), val missing: Set<Need> = emptySet(), val warnings: Set<TaskWarning> = emptySet(),
    val bytes: Int = 0, val fits: Pair<String, Int>? = null, val saved: Boolean = true,
) {
    val rows get() = TaskEditor.rows(task.steps)
    val unfinished get() = task.steps.allActions().any { ActionRegistry.problems(it).isNotEmpty() }
    val ready get() = task.name.isNotBlank() && task.steps.allActions().isNotEmpty() && !unfinished && TaskJson.isAcceptable(task)
}

fun builderUi(task: TaskDef, tags: List<SavedTag> = emptyList(), routes: Map<SystemSwitch, ProviderKind> = emptyMap(), allowed: (Need) -> Boolean = { true }, saved: Boolean = true): BuilderUi {
    val bytes = TagSize.usedBytes(listOf(RecordCodec.encode(Draft.of(RecordType.Task, FieldId.TaskJson to TaskJson.encode(task)))))
    return BuilderUi(
        task, tags.firstOrNull { it.mainType == RecordType.Task && it.summary == task.name && task.name.isNotBlank() }?.name, routes,
        task.steps.allActions().mapNotNull { ActionRegistry[it.action]?.need }.filterNot(allowed).toSet(), TaskChecks.warnings(task.steps), bytes, TagSize.smallestNtag(bytes), saved,
    )
}

@HiltViewModel
class BuilderViewModel @Inject constructor(private val library: Library, private val control: SystemControl, private val permissions: Permissions, private val bench: TagWorkbench, private val desk: ScanDesk) : ViewModel() {
    private val task = MutableStateFlow(TaskDef(UUID.randomUUID().toString().take(8), ""))
    private val saved = MutableStateFlow(true)
    private val check = MutableStateFlow(0)
    private var started = false
    val ui: StateFlow<BuilderUi> = combine(task, library.tags, check, saved) { t, tags, _, s -> builderUi(t, tags, SystemSwitch.entries.associateWith { control.routeFor(it) }, permissions::has, s) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), builderUi(task.value))

    fun open(id: String?, action: String?) { if (started) return; started = true; viewModelScope.launch {
        id?.let { library.task(it) }?.let { task.value = it }
        if (action != null) (ActionRegistry[action]?.let { ActionRegistry.blank(it) } ?: ActionRegistry.Logic.entries.firstOrNull { it.name == action }?.let { ActionRegistry.blank(it) })?.let { add(Slot(), it) }
    } }
    fun change(t: TaskDef) { task.value = t; saved.value = false }
    private fun steps(l: List<Step>) = change(task.value.copy(steps = l))
    fun add(slot: Slot, step: Step) = steps(TaskEditor.append(task.value.steps, slot, step))
    fun replace(path: StepPath, step: Step) = steps(TaskEditor.replace(task.value.steps, path, step))
    fun remove(path: StepPath) = steps(TaskEditor.remove(task.value.steps, path))
    fun move(path: StepPath, down: Boolean): StepPath { val (l, p) = TaskEditor.move(task.value.steps, path, down); if (l != task.value.steps) steps(l); return p }
    fun recheck() { check.value++ }
    fun permissionPage(need: Need) = permissions.request(need)
    fun save(then: (() -> Unit)? = null) { viewModelScope.launch { library.saveTask(task.value); saved.value = true; then?.invoke() } }
    fun delete(then: () -> Unit) { viewModelScope.launch { library.deleteTask(task.value.id); then() } }

    fun write() {
        val t = task.value
        val records = listOf(RecordCodec.encode(Draft.of(RecordType.Task, FieldId.TaskJson to TaskJson.encode(t))))
        viewModelScope.launch { library.saveTask(t); saved.value = true }
        bench.start(TagJob(JobKind.Write, writes = true, recordCount = 1) { ops, session ->
            val password = desk.passwordFor(session.identity.uid)
            val done = ops.write(records, WriteOptions(password = password))
            desk.note(HistoryAction.Write, ops, session.identity.uid, password)
            WriteReport(1, done.bytes, done.checked, locked = false)
        })
    }
}

@Composable
fun TaskBuilderRoute(id: String?, action: String?, vm: BuilderViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    val context = LocalContext.current
    LaunchedEffect(Unit) { vm.open(id, action) }
    LifecycleResumeEffect(Unit) { vm.recheck(); onPauseOrDispose { } }
    TaskBuilderScreen(
        ui, { nav.back() }, vm::change, vm::add, vm::replace, vm::remove, vm::move, { vm.save { nav.back() } }, { vm.save { nav.open(Route.RunTask(ui.task.id)) } }, { vm.delete { nav.back() } },
        { vm.write(); nav.open(Route.Touch) }, { runCatching { context.startActivity(vm.permissionPage(it)) } }, { nav.open(Route.Advanced) },
    )
}

@Composable
fun TaskBuilderScreen(
    ui: BuilderUi, onBack: () -> Unit = {}, onChange: (TaskDef) -> Unit = {}, onAdd: (Slot, Step) -> Unit = { _, _ -> }, onReplace: (StepPath, Step) -> Unit = { _, _ -> }, onRemove: (StepPath) -> Unit = {}, onMove: (StepPath, Boolean) -> StepPath = { p, _ -> p },
    onSave: () -> Unit = {}, onTest: () -> Unit = {}, onDelete: () -> Unit = {}, onWrite: () -> Unit = {}, onAllow: (Need) -> Unit = {}, onAdvanced: () -> Unit = {},
) {
    val t = ui.task
    val context = LocalContext.current
    var adding by remember { mutableStateOf<Slot?>(null) }
    var editing by remember { mutableStateOf<StepPath?>(null) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    val leave = { if (ui.saved || t.steps.isEmpty()) onBack() else leaving = true }
    androidx.activity.compose.BackHandler(!ui.saved && t.steps.isNotEmpty()) { leaving = true }
    ToolScreen(
        t.name.ifBlank { stringResource(R.string.new_task) }, leave, headlineMaxLines = 2, spacing = 6.dp,
        subtitle = ui.livesOn?.let { stringResource(R.string.lives_on, it) } ?: if (t.steps.isEmpty()) null else if (ui.fits != null) stringResource(R.string.size_on_tag, ui.bytes, ui.fits.first) else stringResource(R.string.size_too_large, ui.bytes),
        actions = {
            RoundButton(D.drawable.ic_play_arrow, stringResource(R.string.tasks_test), onTest, enabled = ui.ready)
            MoreMenu(listOf(MenuEntry(stringResource(R.string.name_and_icon), D.drawable.ic_edit) { naming = true }, MenuEntry(stringResource(D.string.save), D.drawable.ic_save) { if (t.name.isBlank()) naming = true else onSave() }, MenuEntry(stringResource(D.string.delete), D.drawable.ic_delete, danger = true) { deleting = true }))
        },
        bottom = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton(stringResource(R.string.tasks_write_to_tag), { if (t.name.isBlank()) naming = true else onWrite() }, Modifier.weight(1f), D.drawable.ic_contactless, enabled = t.steps.isNotEmpty() && !ui.unfinished && ui.fits != null)
                SideButton(D.drawable.ic_add, stringResource(R.string.add_step), { adding = Slot() })
            }
        },
    ) {
        if (t.steps.isEmpty()) EmptyState(D.drawable.ic_bolt, stringResource(R.string.first_step), stringResource(R.string.first_step_text), form = Form.Moment) { PillButton(stringResource(R.string.add_step), { adding = Slot() }, icon = D.drawable.ic_add, tone = Tones.primary) }
        val rows = ui.rows
        rows.forEachIndexed { i, row ->
            key(i) {
                when (row) {
                    is Row.OtherwiseRow -> LogicRow(stringResource(R.string.otherwise), D.drawable.ic_compare_arrows, row.depth, null) { adding = Slot(row.path.parents + (row.path.index to Branch.Otherwise)) }
                    is Row.StepRow -> when (val s = row.step) {
                        is Step.If -> LogicRow(conditionText(context, s.condition), if (s.condition is Condition.Days) D.drawable.ic_calendar_month else D.drawable.ic_timer, row.depth, { editing = row.path }) { adding = Slot(row.path.parents + (row.path.index to Branch.Then)) }
                        is Step.Repeat -> LogicRow(pluralStringResource(R.plurals.repeat_times, s.times, s.times), D.drawable.ic_repeat, row.depth, { editing = row.path }) { adding = Slot(row.path.parents + (row.path.index to Branch.Body)) }
                        else -> StepLine(row, s, ui.routes, onMove) { editing = row.path }
                    }
                }
            }
        }
        if (t.steps.isNotEmpty()) {
            ui.missing.forEach { need ->
                Note(stringResource(if (need == Need.ModifySettings) R.string.need_settings else R.string.need_dnd), title = stringResource(R.string.need_title), tone = Tones.pink) { PillButton(stringResource(R.string.tasks_allow), { onAllow(need) }, Modifier.padding(top = 10.dp), tone = Tones.onPink) }
            }
            if (TaskWarning.ConnectionLostBeforeWebRequest in ui.warnings) Note(stringResource(R.string.warn_connection), title = stringResource(R.string.warn_title), tone = Tones.yellow)
            if (t.steps.allActions().any { ActionRegistry[it.action]?.switch != null && ActionRegistry[it.action]?.isAutomatic(ui.routes) == false })
                Note(stringResource(R.string.panel_note), title = stringResource(R.string.panel_note_title)) { PillButton(stringResource(R.string.tasks_advanced), onAdvanced, Modifier.padding(top = 10.dp), icon = D.drawable.ic_admin_panel_settings) }
            if (t.steps.allActions().any { it.action == "join_wifi" && !it.params["password"].isNullOrEmpty() }) Note(stringResource(R.string.password_on_tag))
            SwitchRow(stringResource(R.string.ask_first), t.askFirst, { onChange(t.copy(askFirst = it)) }, RoundedCornerShape(30.dp), Modifier.padding(top = 6.dp), subtitle = stringResource(R.string.ask_first_text), tone = Tone(Tagalong.colors.surfaceContainer, Tagalong.colors.onSurface))
        }
    }
    adding?.let { slot -> StepPicker(ui.routes, { adding = null }) { step -> adding = null; onAdd(slot, step); (step as? Step.Action)?.let { a -> if (ActionRegistry.problems(a).isNotEmpty()) editing = TaskEditor.rows(TaskEditor.append(t.steps, slot, step)).filterIsInstance<Row.StepRow>().last { it.path.parents == slot.parents }.path } } }
    editing?.let { path -> TaskEditor.get(t.steps, path)?.let { step -> StepEditor(step, ui.routes, { onReplace(path, it) }, { editing = null; onRemove(path) }) { editing = null } } }
    if (naming) NameSheet(t, onChange) { naming = false }
    if (deleting) ConfirmDialog(stringResource(R.string.tasks_delete_title), stringResource(R.string.tasks_delete_text), stringResource(D.string.delete), { deleting = false; onDelete() }, { deleting = false }, danger = true)
    if (leaving) ConfirmDialog(stringResource(R.string.keep_title), stringResource(R.string.tasks_keep_text), stringResource(D.string.save), { leaving = false; if (t.name.isBlank()) naming = true else onSave() }, { leaving = false; onBack() }, dismiss = stringResource(R.string.discard))
}

@Composable
private fun LogicRow(text: String, icon: Int, depth: Int, onEdit: (() -> Unit)?, onAdd: () -> Unit) {
    val y = Tones.yellow
    ItemRow(text, RoundedCornerShape(24.dp), Modifier.padding(start = (22 * depth).dp), onClick = onEdit, onClickLabel = stringResource(D.string.edit), tone = y, leading = { RowIcon(icon) }, trailing = { PlainIconButton(D.drawable.ic_add, stringResource(R.string.add_step_here, text), onAdd) })
}

@Composable
private fun StepLine(row: Row.StepRow, step: Step, routes: Map<SystemSwitch, ProviderKind>, onMove: (StepPath, Boolean) -> StepPath, onEdit: () -> Unit) {
    val context = LocalContext.current
    val action = step as? Step.Action
    val spec = action?.let { ActionRegistry[it.action] }
    val title = spec?.let { stringResource(it.look.title) } ?: stringResource(R.string.l_wait)
    val broken = action != null && ActionRegistry.problems(action).isNotEmpty()
    val about = if (step is Step.Wait) pluralStringResource(R.plurals.seconds, step.seconds, step.seconds) else listOf(if (broken) stringResource(R.string.tasks_not_finished) else describe(context, action!!), spec?.let { routeText(it, routes) }.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ")
    val up = stringResource(R.string.tasks_move_up); val down = stringResource(R.string.tasks_move_down)
    val inOtherwise = row.path.parents.lastOrNull()?.second == Branch.Otherwise
    val path by rememberUpdatedState(row.path)
    val handle = stringResource(R.string.drag, title)
    val haptics = LocalHaptics.current
    ItemRow(
        title, RoundedCornerShape(33.dp), Modifier.padding(start = (22 * row.depth).dp).semantics { customActions = listOf(CustomAccessibilityAction(up) { onMove(row.path, false); true }, CustomAccessibilityAction(down) { onMove(row.path, true); true }) },
        subtitle = about, onClick = onEdit, onClickLabel = stringResource(D.string.edit),
        leading = { Badge(if (inOtherwise) Form.Inspect else Form.Everyday, spec?.look?.icon ?: D.drawable.ic_hourglass_empty, if (inOtherwise) Tones.pink else Tones.mint, size = 50.dp) },
        trailing = {
            Box(Modifier.size(48.dp).semantics { contentDescription = handle }.pointerInput(Unit) {
                var moved = 0f
                var at = path
                val line = 72.dp.toPx()
                fun step(down: Boolean) { val to = onMove(at, down); if (to != at) haptics.tick(); at = to }
                detectVerticalDragGestures({ moved = 0f; at = path; haptics.tick() }) { change, dy ->
                    change.consume(); moved += dy
                    if (moved > line) { moved -= line; step(true) } else if (moved < -line) { moved += line; step(false) }
                }
            }, Alignment.Center) { Symbol(D.drawable.ic_drag_indicator, Modifier.size(24.dp)) }
        },
    )
}

@Composable
private fun StepPicker(routes: Map<SystemSwitch, ProviderKind>, onClose: () -> Unit, onPick: (Step) -> Unit) {
    var query by remember { mutableStateOf("") }
    val resources = LocalResources.current
    Sheet(onClose, stringResource(R.string.add_step)) {
        SearchField(query, { query = it }, stringResource(R.string.search_actions))
        val logic = ActionRegistry.Logic.entries.filter { query.isBlank() || resources.getString(it.look.title).contains(query.trim(), true) }
        if (logic.isNotEmpty()) { SectionTitle(stringResource(ActionCategory.Logic.title)); Segments(logic) { l, shape -> ItemRow(stringResource(l.look.title), shape, onClick = { onPick(ActionRegistry.blank(l)) }, leading = { Badge(Form.Protect, l.look.icon, Tones.yellow) }) } }
        ActionCategory.entries.forEach { c ->
            val found = ActionRegistry.all.filter { it.category == c && (query.isBlank() || resources.getString(it.look.title).contains(query.trim(), true)) }
            if (found.isNotEmpty()) { SectionTitle(stringResource(c.title)); ActionList(found, routes) { onPick(ActionRegistry.blank(it)) } }
        }
    }
}

@Composable
private fun StepEditor(step: Step, routes: Map<SystemSwitch, ProviderKind>, onChange: (Step) -> Unit, onRemove: () -> Unit, onClose: () -> Unit) {
    val spec = (step as? Step.Action)?.let { ActionRegistry[it.action] }
    val title = when (step) {
        is Step.Action -> spec?.let { stringResource(it.look.title) }.orEmpty(); is Step.If -> stringResource(if (step.condition is Condition.Days) R.string.l_day else R.string.l_time)
        is Step.Wait -> stringResource(R.string.l_wait); is Step.Repeat -> stringResource(R.string.l_repeat)
    }
    Sheet(onClose, title) {
        when (step) {
            is Step.Action -> {
                val bad = ActionRegistry.problems(step)
                spec?.let { Text(stringResource(if (it.isAutomatic(routes)) R.string.automatic_text else if (it.switch != null) R.string.panel_text else R.string.app_text), style = Type.small, color = Tagalong.colors.onSurfaceVariant) }
                spec?.params?.forEach { p -> ParamEditor(p, step.params[p.key].orEmpty(), p.key in bad) { v -> onChange(step.copy(params = step.params + (p.key to v))) } }
            }
            is Step.If -> when (val c = step.condition) {
                is Condition.TimeBetween -> { TimeRow(stringResource(R.string.from), c.from) { onChange(step.copy(condition = c.copy(from = it))) }; TimeRow(stringResource(R.string.until), c.until) { onChange(step.copy(condition = c.copy(until = if (it == 0) 1440 else it))) } }
                is Condition.Days -> DayPicker(c.days) { onChange(step.copy(condition = Condition.Days(it))) }
            }
            is Step.Wait -> SliderRow(pluralStringResource(R.plurals.seconds, step.seconds, step.seconds), step.seconds, 1..TaskJson.MAX_WAIT_SECONDS) { onChange(Step.Wait(it)) }
            is Step.Repeat -> SliderRow(pluralStringResource(R.plurals.repeat_times, step.times, step.times), step.times, 1..TaskJson.MAX_REPEAT) { onChange(step.copy(times = it)) }
        }
        ButtonRow { BigButton(stringResource(D.string.done), onClose); BigButton(stringResource(R.string.remove), onRemove, icon = D.drawable.ic_delete, tone = Tones.quiet, corner = 24.dp) }
    }
}

@Composable
private fun ParamEditor(p: ParamSpec, value: String, bad: Boolean, onChange: (String) -> Unit) {
    val context = LocalContext.current
    val label = stringResource(p.label)
    val problem = if (bad && value.isNotEmpty()) stringResource(if (p.kind == ParamKind.Url) R.string.bad_url else R.string.bad_value) else null
    when (p.kind) {
        ParamKind.OnOff -> listOf(ActionRegistry.ON, ActionRegistry.OFF, ActionRegistry.TOGGLE).let { values -> ConnectedButtons(values.map { onOffName(context, it) }, values.indexOf(value), { onChange(values[it]) }) }
        ParamKind.Percent -> SliderRow("$label, $value%", value.toIntOrNull() ?: 0, 0..100, onChange = { onChange(it.toString()) })
        ParamKind.Time -> TimeRow(label, value.toIntOrNull() ?: 0) { onChange(it.toString()) }
        ParamKind.Days -> { Text(stringResource(R.string.repeat_on), style = Type.small, color = Tagalong.colors.onSurfaceVariant); DayPicker(value.map { it.digitToInt() }.toSet()) { onChange(it.sorted().joinToString("")) } }
        ParamKind.Choice, ParamKind.WebMethod -> ConnectedButtons(p.choices.map { choiceName(context, it) }, p.choices.indexOf(value), { onChange(p.choices[it]) })
        ParamKind.App -> AppField(label, value, onChange, problem)
        else -> Field(
            label, value, onChange, secret = p.kind == ParamKind.Secret, singleLine = p.kind != ParamKind.LongText, problem = problem, placeholder = if (p.kind == ParamKind.Url) "https://" else null,
            keyboard = when (p.kind) { ParamKind.Minutes, ParamKind.Seconds -> KeyboardType.Number; ParamKind.Url -> KeyboardType.Uri; ParamKind.Phone -> KeyboardType.Phone; ParamKind.Email -> KeyboardType.Email; else -> KeyboardType.Text },
        )
    }
}

@Composable
private fun TimeRow(label: String, minutes: Int, onChange: (Int) -> Unit) {
    val context = LocalContext.current
    ItemRow(if (minutes == 1440) stringResource(R.string.midnight) else clock(context, minutes), RoundedCornerShape(24.dp), subtitle = label, onClick = { TimePickerDialog(context, { _, h, m -> onChange(h * 60 + m) }, minutes / 60 % 24, minutes % 60, DateFormat.is24HourFormat(context)).show() }, trailing = { Symbol(D.drawable.ic_schedule) })
}

@Composable
private fun SliderRow(text: String, value: Int, range: IntRange, onChange: (Int) -> Unit) = Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
    Column(Modifier.padding(16.dp, 12.dp)) { Text(text, style = Type.item); Slider(value.toFloat(), { onChange(it.toInt()) }, Modifier.semantics { contentDescription = text }, valueRange = range.first.toFloat()..range.last.toFloat()) }
}

@Composable
private fun DayPicker(days: Set<Int>, onChange: (Set<Int>) -> Unit) {
    val short = stringArrayResource(R.array.days_short)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val haptics = LocalHaptics.current
        (1..7).forEach { d ->
            val on = d in days
            val tone = if (on) Tones.primary else Tones.quiet
            Box(Modifier.clip(CircleShape).background(tone.container).semantics { selected = on }.clickable(role = Role.Checkbox) { haptics.tick(); onChange(if (on) days - d else days + d) }.heightIn(min = 48.dp).padding(horizontal = 14.dp), Alignment.Center) { Text((if (on) "✓ " else "") + short[d - 1], style = Type.label, color = tone.content) }
        }
    }
}

@Composable
private fun NameSheet(t: TaskDef, onChange: (TaskDef) -> Unit, onClose: () -> Unit) = Sheet(onClose, stringResource(R.string.name_and_icon)) {
    Field(stringResource(D.string.field_name), t.name, { onChange(t.copy(name = it.take(40))) })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TaskLook.entries.forEach { l ->
            val on = l == t.look
            PillButton(stringResource(l.title), { onChange(t.copy(look = l)) }, Modifier.semantics { selected = on }, l.icon, if (on) Tones.primary else Tones.quiet)
        }
    }
    BigButton(stringResource(D.string.done), onClose, Modifier.fillMaxWidth(), enabled = t.name.isNotBlank())
}
