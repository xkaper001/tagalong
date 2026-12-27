package dev.xkaper.tagalong.feature.tools

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import dev.xkaper.tagalong.core.designsystem.*
import dev.xkaper.tagalong.core.designsystem.Card
import dev.xkaper.tagalong.core.designsystem.R as D
import dev.xkaper.tagalong.core.nfc.TagJob
import dev.xkaper.tagalong.core.nfc.TagWorkbench

/** Owns at most one job. Leaving the screen stops only that job, never the next screen's. */
abstract class JobViewModel(protected val bench: TagWorkbench) : ViewModel() {
    protected var job: TagJob? = null
        private set
    protected fun begin(job: TagJob) { this.job = job; bench.start(job) }
    override fun onCleared() { job?.let(bench::cancel) }
}

enum class ToolGroup(val title: Int, val form: Form) { Main(0, Form.Everyday), Everyday(R.string.g_everyday, Form.Everyday), Inspect(R.string.g_inspect, Form.Inspect), Protect(R.string.g_protect, Form.Protect), Expert(R.string.g_expert, Form.Expert) }

enum class Tool(val group: ToolGroup, val title: Int, val text: Int, val icon: Int, val route: Route) {
    Copy(ToolGroup.Main, R.string.t_copy, R.string.t_copy_x, D.drawable.ic_content_copy, Route.Copy),
    Protect(ToolGroup.Main, R.string.t_protect, R.string.t_protect_x, D.drawable.ic_lock, Route.Protect(0)),
    Memory(ToolGroup.Main, R.string.t_memory, R.string.t_memory_x, D.drawable.ic_memory, Route.Memory),
    BeTag(ToolGroup.Main, R.string.t_betag, R.string.t_betag_x, D.drawable.ic_cell_tower, Route.Card),
    Erase(ToolGroup.Everyday, R.string.t_erase, R.string.t_erase_x, D.drawable.ic_ink_eraser, Route.Erase(0)),
    WriteMany(ToolGroup.Everyday, R.string.t_many, R.string.t_many_x, D.drawable.ic_layers, Route.WriteMany),
    Format(ToolGroup.Everyday, R.string.t_format, R.string.t_format_x, D.drawable.ic_mop, Route.Erase(1)),
    Qr(ToolGroup.Everyday, R.string.t_qr, R.string.t_qr_x, D.drawable.ic_qr_code_2, Route.Qr()),
    Compare(ToolGroup.Everyday, R.string.t_compare, R.string.t_compare_x, D.drawable.ic_compare_arrows, Route.Compare),
    ChipCheck(ToolGroup.Inspect, R.string.t_check, R.string.t_check_x, D.drawable.ic_verified, Route.ChipCheck),
    Counter(ToolGroup.Inspect, R.string.t_counter, R.string.t_counter_x, D.drawable.ic_speed, Route.TapCounter),
    SaveDump(ToolGroup.Inspect, R.string.t_dump, R.string.t_dump_x, D.drawable.ic_download, Route.SaveDump),
    Restore(ToolGroup.Inspect, R.string.t_restore, R.string.t_restore_x, D.drawable.ic_upload, Route.Restore),
    Transit(ToolGroup.Inspect, R.string.t_transit, R.string.t_transit_x, D.drawable.ic_directions_bus, Route.Transit),
    Antenna(ToolGroup.Inspect, R.string.t_antenna, R.string.t_antenna_x, D.drawable.ic_touch_app, Route.Antenna),
    SetPassword(ToolGroup.Protect, R.string.t_password, R.string.t_password_x, D.drawable.ic_password, Route.Protect(0)),
    RemovePassword(ToolGroup.Protect, R.string.t_unpassword, R.string.t_unpassword_x, D.drawable.ic_lock_open, Route.Protect(2)),
    Lock(ToolGroup.Protect, R.string.t_lock, R.string.t_lock_x, D.drawable.ic_lock, Route.Protect(1)),
    Keys(ToolGroup.Protect, R.string.t_keys, R.string.t_keys_x, D.drawable.ic_key, Route.Keys),
    Console(ToolGroup.Expert, R.string.t_console, R.string.t_console_x, D.drawable.ic_terminal, Route.Console),
    Mirror(ToolGroup.Expert, R.string.t_mirror, R.string.t_mirror_x, D.drawable.ic_fingerprint, Route.LinkMirror),
    Wipe(ToolGroup.Expert, R.string.t_wipe, R.string.t_wipe_x, D.drawable.ic_restart_alt, Route.Erase(2)),
    Webhook(ToolGroup.Expert, R.string.t_webhook, R.string.t_webhook_x, D.drawable.ic_web, Route.Webhook),
    EditBytes(ToolGroup.Expert, R.string.t_bytes, R.string.t_bytes_x, D.drawable.ic_code, Route.EditBytes),
}

@Composable
private fun ToolGroup.tone() = when (this) { ToolGroup.Inspect -> Tones.yellow; ToolGroup.Protect -> Tones.pink; ToolGroup.Expert -> Tones.green; else -> Tones.mint }

@Composable
fun ToolsRoute() { val nav = LocalNavigator.current; ToolsScreen(nav::open) }

@Composable
fun ToolsScreen(onOpen: (Route) -> Unit = {}) {
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val resources = LocalResources.current
    @Composable fun Rows(tools: List<Tool>) = Segments(tools) { t, shape -> ItemRow(stringResource(t.title), shape, subtitle = stringResource(t.text), onClick = { onOpen(t.route) }, leading = { Badge(t.group.form, t.icon, t.group.tone()) }) }
    Screen(spacing = 8.dp, top = { HomeRow {
        RoundButton(if (searching) D.drawable.ic_close else D.drawable.ic_search, stringResource(if (searching) D.string.close else D.string.search), { searching = !searching; query = "" })
        RoundButton(D.drawable.ic_settings, stringResource(D.string.settings), { onOpen(Route.Settings) })
    } }) {
        Headline(stringResource(R.string.toolbox), Modifier.padding(horizontal = 4.dp).padding(bottom = 6.dp), maxLines = 1)
        if (searching) SearchField(query, { query = it }, stringResource(R.string.search_tools))
        if (query.isNotBlank()) {
            val found = Tool.entries.filter { t -> listOf(t.title, t.text).any { resources.getString(it).contains(query.trim(), true) } }
            if (found.isEmpty()) EmptyState(D.drawable.ic_search, stringResource(R.string.tools_nothing_found), stringResource(R.string.tools_nothing_found_text), form = Form.Inspect) else Rows(found)
            return@Screen
        }
        val looks = listOf(Form.Everyday to Tones.mint, Form.Protect to Tones.pink, Form.Inspect to Tones.yellow, Form.Featured to Tones.green)
        // Each tile keeps its small corner towards the middle of the block.
        val shapes = listOf(RoundedCornerShape(44.dp, 44.dp, 14.dp, 44.dp), RoundedCornerShape(44.dp, 44.dp, 44.dp, 14.dp), RoundedCornerShape(44.dp, 14.dp, 44.dp, 44.dp), RoundedCornerShape(14.dp, 44.dp, 44.dp, 44.dp))
        val columns = if (LocalDensity.current.fontScale > 1.4f) 1 else 2
        Tool.entries.filter { it.group == ToolGroup.Main }.withIndex().chunked(columns).forEach { row ->
            Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                row.forEach { (i, t) ->
                    val (form, tone) = looks[i]
                    Card(Modifier.weight(1f).fillMaxHeight(), tone, shapes[i], { onOpen(t.route) }) {
                        Column(Modifier.fillMaxWidth().padding(18.dp)) {
                            Badge(form, t.icon, if (i == 3) Tone(Color.White, tone.container) else Tone(tone.content, tone.container), size = 58.dp, iconSize = 28.dp)
                            Spacer(Modifier.height(20.dp)); FitText(stringResource(t.title), Type.cardTitle.copy(fontSize = Type.cardTitle.fontSize * 1.12f)); Text(stringResource(t.text), style = Type.small)
                        }
                    }
                }
            }
        }
        ToolGroup.entries.drop(1).forEach { g ->
            SectionTitle(stringResource(g.title), Modifier.padding(start = 4.dp, top = 14.dp, bottom = 4.dp))
            Rows(Tool.entries.filter { it.group == g })
        }
    }
}
