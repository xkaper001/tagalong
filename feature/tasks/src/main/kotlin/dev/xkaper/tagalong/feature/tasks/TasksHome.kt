package dev.xkaper.tagalong.feature.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import android.content.Context
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.xkaper.tagalong.core.data.Library
import dev.xkaper.tagalong.core.data.SettingsStore
import dev.xkaper.tagalong.core.system.LiveUpdates
import dev.xkaper.tagalong.core.designsystem.*
import dev.xkaper.tagalong.core.designsystem.R as D
import dev.xkaper.tagalong.core.system.ProviderKind
import dev.xkaper.tagalong.core.system.SystemControl
import dev.xkaper.tagalong.core.tasks.*
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.*
import javax.inject.Inject

/** [routes] says, for this phone, which switches work by themselves. */
data class TasksUi(val tasks: List<TaskDef> = emptyList(), val routes: Map<SystemSwitch, ProviderKind> = emptyMap(), val loaded: Boolean = true, /** Live Updates are off, and the user has not said no. */ val offerLive: Boolean = false)

fun ActionSpec.isAutomatic(routes: Map<SystemSwitch, ProviderKind>) = if (switch != null) (routes[switch] ?: ProviderKind.Panel) != ProviderKind.Panel else !opensSomething

@HiltViewModel
class TasksViewModel @Inject constructor(library: Library, control: SystemControl, private val settings: SettingsStore, @ApplicationContext private val context: Context) : ViewModel() {
    private val live = MutableStateFlow(LiveUpdates.isOn(context))
    /** After a visit to the system's settings. */
    fun look() { live.value = LiveUpdates.isOn(context) }
    fun hideLive() { viewModelScope.launch { settings.update { it.copy(liveHintSeen = true) } } }
    val ui: StateFlow<TasksUi> = combine(library.tasks, flow { emit(SystemSwitch.entries.associateWith { control.routeFor(it) }) }, live, settings.settings) { t, r, l, s -> TasksUi(t, r, offerLive = l == false && !s.liveHintSeen && t.isNotEmpty()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TasksUi(loaded = false))
}

@Composable
fun TasksRoute(vm: TasksViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    val context = LocalContext.current
    LifecycleResumeEffect(vm) { vm.look(); onPauseOrDispose { } }
    TasksScreen(ui, nav::open, { LiveUpdates.openPage(context) }, vm::hideLive)
}

@Composable
fun TasksScreen(ui: TasksUi, onOpen: (Route) -> Unit = {}, onLive: () -> Unit = {}, onHideLive: () -> Unit = {}) {
    val resources = LocalResources.current
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf<ActionCategory?>(null) }
    Screen(
        spacing = 8.dp,
        top = { HomeRow {
            RoundButton(if (searching) D.drawable.ic_close else D.drawable.ic_search, stringResource(if (searching) D.string.close else D.string.search), { searching = !searching; query = "" })
            RoundButton(D.drawable.ic_settings, stringResource(D.string.settings), { onOpen(Route.Settings) })
        } },
        floating = { BigButton(stringResource(R.string.new_task), { onOpen(Route.TaskBuilder()) }, icon = D.drawable.ic_add, corner = 26.dp, minHeight = 60.dp) },
    ) {
        Headline(stringResource(R.string.one_tap), Modifier.padding(horizontal = 4.dp).padding(bottom = 4.dp), 46.sp)
        if (searching) SearchField(query, { query = it }, stringResource(R.string.search_tasks))
        val tasks = ui.tasks.filter { it.name.contains(query.trim(), true) }
        if (query.isNotBlank()) {
            val actions = ActionRegistry.all.filter { resources.getString(it.look.title).contains(query.trim(), true) }
            if (tasks.isNotEmpty()) Segments(tasks) { t, shape -> ItemRow(t.name, shape, onClick = { onOpen(Route.TaskBuilder(t.id)) }, leading = { Badge(t.look.form, t.look.icon, Tones.mint) }, trailing = { Chevron() }) }
            if (actions.isNotEmpty()) { SectionTitle(stringResource(R.string.actions), Modifier.padding(4.dp, 8.dp, 4.dp, 0.dp)); ActionList(actions, ui.routes) { onOpen(Route.TaskBuilder(action = it.id)) } }
            if (tasks.isEmpty() && actions.isEmpty()) EmptyState(D.drawable.ic_search, stringResource(R.string.tasks_nothing_found), stringResource(R.string.tasks_nothing_found_text), form = Form.Inspect)
        } else {
            if (tasks.isEmpty() && ui.loaded) EmptyState(D.drawable.ic_bolt, stringResource(R.string.tasks_no_tasks), stringResource(R.string.no_tasks_text), form = Form.Moment)
            if (ui.offerLive) Note(stringResource(R.string.live_offer_text), title = stringResource(R.string.live_offer), tone = Tones.yellow) {
                FlowRow(Modifier.padding(top = 10.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                    PillButton(stringResource(R.string.live_turn_on), onLive, icon = D.drawable.ic_bolt)
                    PillButton(stringResource(R.string.live_not_now), onHideLive, tone = Tones.quiet)
                }
            }
            tasks.firstOrNull()?.let { FirstTask(it, onOpen) }
            val columns = if (LocalDensity.current.fontScale > 1.4f) 1 else 2
            tasks.drop(1).chunked(columns).forEachIndexed { r, row ->
                Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                    row.forEachIndexed { c, t ->
                        val left = c == 0
                        val tone = listOf(Tones.pink, Tones.yellow, Tones.mint, Tones.pink)[(r * columns + c) % 4]
                        Card(Modifier.weight(1f).fillMaxHeight(), tone, if (left) RoundedCornerShape(44.dp, 14.dp, 44.dp, 14.dp) else RoundedCornerShape(14.dp, 44.dp, 14.dp, 44.dp), { onOpen(Route.TaskBuilder(t.id)) }) {
                            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                                Badge(t.look.form, t.look.icon, Tone(tone.content, tone.container), size = 54.dp, iconSize = 27.dp)
                                Spacer(Modifier.height(26.dp))
                                FitText(t.name, Type.cardTitle, maxLines = 2)
                                Text(steps(t), style = Type.small)
                            }
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            SectionTitle(stringResource(R.string.every_action), Modifier.padding(start = 4.dp, top = 14.dp, bottom = 4.dp))
            Segments(ActionCategory.entries) { c, shape ->
                ItemRow(stringResource(c.title), shape, onClick = { category = c }, leading = { RowIcon(c.icon) }, trailing = { Text(ActionRegistry.count(c).toString(), style = Type.label, color = Tagalong.colors.onSurfaceVariant); Spacer(Modifier.width(8.dp)); Chevron() })
            }
            Spacer(Modifier.height(74.dp))
        }
    }
    category?.let { c ->
        Sheet({ category = null }, stringResource(c.title)) {
            if (c == ActionCategory.Logic) Segments(ActionRegistry.Logic.entries) { l, shape -> ItemRow(stringResource(l.look.title), shape, onClick = { category = null; onOpen(Route.TaskBuilder(action = l.name)) }, leading = { Badge(Form.Protect, l.look.icon, Tones.yellow) }) }
            else ActionList(ActionRegistry.all.filter { it.category == c }, ui.routes) { category = null; onOpen(Route.TaskBuilder(action = it.id)) }
        }
    }
}

@Composable fun steps(t: TaskDef): String = t.steps.allActions().size.let { pluralStringResource(R.plurals.steps, it, it) }

/** Each action says before it is added whether this phone can do it alone. */
@Composable
fun ActionList(actions: List<ActionSpec>, routes: Map<SystemSwitch, ProviderKind>, onPick: (ActionSpec) -> Unit) = Segments(actions) { a, shape ->
    ItemRow(stringResource(a.look.title), shape, subtitle = routeText(a, routes), onClick = { onPick(a) }, leading = { Badge(Form.Everyday, a.look.icon, Tones.mint) })
}

@Composable
fun routeText(a: ActionSpec, routes: Map<SystemSwitch, ProviderKind>) = stringResource(when { a.isAutomatic(routes) -> R.string.automatic; a.switch != null -> R.string.opens_panel; else -> R.string.opens_app })

@Composable
private fun FirstTask(t: TaskDef, onOpen: (Route) -> Unit) {
    val tone = Tones.green
    val x = Tagalong.extra
    Card(Modifier.fillMaxWidth(), tone, RoundedCornerShape(44.dp)) {
        Box(Modifier.fillMaxWidth()) {
            FormBox(Form.Everyday, x.barMint, Modifier.align(Alignment.TopEnd).offset(28.dp, (-22).dp).size(152.dp)) { Symbol(t.look.icon, Modifier.size(82.dp), tint = x.codeBackground) }
            Column(Modifier.fillMaxWidth().padding(22.dp)) {
                val c = LocalContext.current
                val first = t.steps.firstOrNull() as? Step.If
                Text(first?.let { conditionText(c, it.condition) } ?: steps(t), Modifier.fillMaxWidth(0.6f), style = Type.label)
                FitText(t.name, Type.headline(36.sp), Modifier.fillMaxWidth(0.62f), maxLines = 2)
                Spacer(Modifier.height(24.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    t.steps.allActions().take(6).forEach { a -> Box(Modifier.size(42.dp).background(x.deepButton, CircleShape), Alignment.Center) { ActionRegistry[a.action]?.let { Symbol(it.look.icon, Modifier.size(22.dp), label = stringResource(it.look.title), tint = x.barMint) } } }
                }
                Spacer(Modifier.height(16.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BigButton(stringResource(R.string.run_now), { onOpen(Route.RunTask(t.id)) }, icon = D.drawable.ic_play_arrow, tone = Tone(x.barMint, x.codeBackground), minHeight = 54.dp)
                    BigButton(stringResource(D.string.edit), { onOpen(Route.TaskBuilder(t.id)) }, icon = D.drawable.ic_edit, tone = tone, minHeight = 54.dp)
                }
            }
        }
    }
}
