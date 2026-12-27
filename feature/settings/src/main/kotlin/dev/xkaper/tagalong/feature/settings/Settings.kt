package dev.xkaper.tagalong.feature.settings

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.xkaper.tagalong.core.system.LiveUpdates
import androidx.lifecycle.viewModelScope
import dev.xkaper.tagalong.core.analytics.Analytics
import dev.xkaper.tagalong.core.data.*
import dev.xkaper.tagalong.core.designsystem.*
import dev.xkaper.tagalong.core.designsystem.Card
import dev.xkaper.tagalong.core.designsystem.R as D
import dev.xkaper.tagalong.core.system.*
import dev.xkaper.tagalong.core.tasks.SystemSwitch
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(private val store: SettingsStore, private val analytics: Analytics) : ViewModel() {
    val analyticsId: String? get() = analytics.id
    val ui: StateFlow<AppSettings> = store.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())
    fun change(f: (AppSettings) -> AppSettings) { viewModelScope.launch { store.update(f) } }
}

@Composable
fun SettingsRoute(vm: SettingsViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var live by remember { mutableStateOf(LiveUpdates.isOn(context)) }
    LifecycleResumeEffect(context) { live = LiveUpdates.isOn(context); onPauseOrDispose { } }
    SettingsScreen(ui, { nav.back() }, vm::change, nav::open, vm.analyticsId, {
        runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY))) }
    }, live, { LiveUpdates.openPage(context) }) { id -> context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("ID", id)) }
}

private const val PRIVACY_POLICY = "https://tagalong.xkaper.dev/privacy"

/** [analyticsId] is what someone has to send to get their usage data deleted. Without analytics there is none. */
@Composable
fun SettingsScreen(s: AppSettings, onBack: () -> Unit = {}, onChange: ((AppSettings) -> AppSettings) -> Unit = {}, onOpen: (Route) -> Unit = {}, analyticsId: String? = null, onPrivacy: () -> Unit = {}, /** Null where the phone has no Live Updates. */ live: Boolean? = null, onLive: () -> Unit = {}, onCopyId: (String) -> Unit = {}) {
    val haptics = LocalHaptics.current
    var language by rememberSaveable { mutableStateOf(false) }
    ToolScreen(stringResource(R.string.make_it_yours), onBack, headlineMaxLines = 1, spacing = 10.dp) {
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(34.dp)) {
            Column(Modifier.padding(12.dp), Arrangement.spacedBy(8.dp)) {
                FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { Palette.entries.forEach { p -> Swatch(p, p.name == s.palette) { onChange { it.copy(palette = p.name) } } } }
                ConnectedButtons(listOf(stringResource(R.string.light), stringResource(R.string.dark), stringResource(R.string.match_phone)), s.theme.ordinal, { i -> onChange { it.copy(theme = ThemeMode.entries[i]) } })
            }
        }
        SectionTitle(stringResource(R.string.when_read), Modifier.padding(start = 4.dp, top = 10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SwitchRow(stringResource(R.string.buzz), s.buzz, { v -> if (v) haptics.success(sample = true); onChange { it.copy(buzz = v) } }, segmentShape(0, 4), subtitle = stringResource(R.string.buzz_text), icon = D.drawable.ic_touch_app)
            SwitchRow(stringResource(R.string.sound), s.sound, { v -> onChange { it.copy(sound = v) } }, segmentShape(1, 4), subtitle = stringResource(R.string.sound_text), icon = if (s.sound) D.drawable.ic_volume_up else D.drawable.ic_volume_off)
            SwitchRow(stringResource(R.string.open_links), s.openLinks, { v -> onChange { it.copy(openLinks = v) } }, segmentShape(2, 4), subtitle = stringResource(if (s.openLinks) R.string.open_links_on else R.string.open_links_off), icon = D.drawable.ic_public)
            SwitchRow(stringResource(R.string.keep), s.keepScans, { v -> onChange { it.copy(keepScans = v) } }, segmentShape(3, 4), subtitle = stringResource(R.string.settings_keep_text), icon = D.drawable.ic_bookmarks)
        }
        SectionTitle(stringResource(R.string.data), Modifier.padding(start = 4.dp, top = 10.dp))
        val rows = listOfNotNull(
            live?.let { Triple(R.string.settings_live, D.drawable.ic_bolt, stringResource(if (it) R.string.settings_live_on else R.string.settings_live_off)) to onLive },
            Triple(R.string.backup, D.drawable.ic_save, s.lastBackup?.let { stringResource(R.string.last_backup, dayText(it)) } ?: stringResource(R.string.no_backup)) to { onOpen(Route.Backup) },
            Triple(R.string.webhook, D.drawable.ic_web, stringResource(if (s.webhookOn) R.string.webhook_on else if (s.webhookUrl.isBlank()) R.string.webhook_none else R.string.webhook_off)) to { onOpen(Route.Webhook) },
            Triple(R.string.settings_advanced, D.drawable.ic_admin_panel_settings, stringResource(R.string.advanced_text)) to { onOpen(Route.Advanced) },
            Triple(R.string.language, D.drawable.ic_language, stringResource(R.string.english)) to { language = true },
            Triple(R.string.open_source, D.drawable.ic_code, stringResource(R.string.open_source_text)) to { onOpen(Route.Licenses) },
        )
        Segments(rows) { (row, go), shape -> ItemRow(stringResource(row.first), shape, subtitle = row.third, onClick = go, leading = { RowIcon(row.second) }, trailing = { Chevron() }) }
        SectionTitle(stringResource(R.string.privacy), Modifier.padding(start = 4.dp, top = 10.dp))
        var copied by remember { mutableStateOf(false) }
        val privacy = listOfNotNull(
            Triple(R.string.privacy_policy, D.drawable.ic_shield, stringResource(R.string.privacy_policy_text)) to onPrivacy,
            analyticsId?.let { id -> Triple(R.string.analytics_id, D.drawable.ic_fingerprint, if (copied) stringResource(R.string.analytics_id_copied) else id) to { onCopyId(id); copied = true } },
        )
        Segments(privacy) { (row, go), shape -> ItemRow(stringResource(row.first), shape, subtitle = row.third, onClick = go, leading = { RowIcon(row.second) }) }
        Text(stringResource(R.string.about), Modifier.padding(6.dp), style = Type.small, color = Tagalong.colors.onSurfaceVariant)
    }
    if (language) ConfirmDialog(stringResource(R.string.language), stringResource(R.string.language_text), stringResource(D.string.ok), { language = false }, { language = false }, dismiss = "")
}

/** What the app is built with. The licences ask to be shown. */
@Composable
fun LicensesRoute() { val nav = LocalNavigator.current; LicensesScreen { nav.back() } }

@Composable
fun LicensesScreen(onBack: () -> Unit = {}) {
    val resources = androidx.compose.ui.platform.LocalResources.current
    val parts = androidx.compose.runtime.produceState(emptyList<String>()) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { resources.openRawResource(R.raw.licenses).bufferedReader().use { it.readText() } }.split(Regex("\n\\s*\n")).map { it.trimEnd() }
    }
    ToolScreen(stringResource(R.string.open_source), onBack, spacing = 10.dp) {
        parts.value.forEach { Text(it, Modifier.padding(horizontal = 4.dp), style = Type.small) }
    }
}

@Composable
private fun Swatch(p: Palette, on: Boolean, onClick: () -> Unit) {
    val name = p.name
    val haptics = LocalHaptics.current
    Column(
        Modifier.clip(RoundedCornerShape(24.dp)).background(if (on) Tagalong.colors.primaryContainer else Tagalong.extra.row).selectable(on, role = Role.RadioButton) { if (!on) haptics.tick(); onClick() }.padding(10.dp, 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(60.dp).clip(if (on) RoundedCornerShape(topStart = 22.dp, topEnd = 4.dp, bottomEnd = 22.dp, bottomStart = 22.dp) else CircleShape)) {
            val h = Size(size.width / 2, size.height / 2)
            drawRect(p.primary, Offset.Zero, h); drawRect(p.primaryContainer, Offset(h.width, 0f), h); drawRect(p.secondary, Offset(0f, h.height), h); drawRect(p.tertiary, Offset(h.width, h.height), h)
        }
        Text((if (on) "✓ " else "") + name, Modifier.padding(top = 6.dp), style = Type.label, color = if (on) Tagalong.colors.onPrimaryContainer else Tagalong.colors.onSurface)
    }
}

data class AdvancedUi(val statuses: Map<ProviderKind, ProviderStatus> = emptyMap(), val routes: Map<SystemSwitch, ProviderKind> = emptyMap(), val results: Map<SystemSwitch, SystemControl.TestResult> = emptyMap(), val testing: SystemSwitch? = null, val useRoot: Boolean = false, val loaded: Boolean = true)

@HiltViewModel
class AdvancedViewModel @Inject constructor(private val control: SystemControl, private val store: SettingsStore) : ViewModel() {
    private val state = MutableStateFlow(AdvancedUi(loaded = false))
    val ui: StateFlow<AdvancedUi> = combine(state, store.settings) { s, p -> s.copy(useRoot = p.useRoot) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), state.value)
    fun refresh() { viewModelScope.launch { val st = control.statuses(); val r = SystemSwitch.entries.associateWith { control.routeFor(it) }; state.update { it.copy(statuses = st, routes = r, loaded = true) } } }
    fun allow(kind: ProviderKind) = control.requestAccess(kind)
    fun useRoot(on: Boolean) { viewModelScope.launch { store.update { it.copy(useRoot = on) }; if (on) control.requestAccess(ProviderKind.Root); refresh() } }
    fun test(s: SystemSwitch) { if (state.value.testing != null) return; viewModelScope.launch { state.update { it.copy(testing = s) }; val r = control.test(s); state.update { it.copy(testing = null, results = it.results + (s to r)) }; refresh() } }
}

@Composable
fun AdvancedRoute(vm: AdvancedViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    val context = androidx.compose.ui.platform.LocalContext.current
    LifecycleResumeEffect(Unit) { vm.refresh(); onPauseOrDispose { } }
    AdvancedScreen(ui, { nav.back() }, vm::allow, vm::useRoot, vm::test, vm::refresh) {
        val app = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
        runCatching { context.startActivity(app ?: android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/"))) }
    }
}

private val SystemSwitch.title get() = when (this) { SystemSwitch.Wifi -> R.string.s_wifi; SystemSwitch.Bluetooth -> R.string.s_bluetooth; SystemSwitch.Hotspot -> R.string.s_hotspot; SystemSwitch.MobileData -> R.string.s_data; SystemSwitch.Airplane -> R.string.s_airplane; SystemSwitch.Nfc -> R.string.s_nfc; SystemSwitch.Location -> R.string.s_location }
private val SystemSwitch.icon get() = when (this) { SystemSwitch.Wifi -> D.drawable.ic_wifi; SystemSwitch.Bluetooth -> D.drawable.ic_bluetooth; SystemSwitch.Hotspot -> D.drawable.ic_wifi_tethering; SystemSwitch.MobileData -> D.drawable.ic_cell_tower; SystemSwitch.Airplane -> D.drawable.ic_airplanemode_active; SystemSwitch.Nfc -> D.drawable.ic_nfc; SystemSwitch.Location -> D.drawable.ic_location_on }

@Composable
fun AdvancedScreen(ui: AdvancedUi, onBack: () -> Unit = {}, onAllow: (ProviderKind) -> Unit = {}, onRoot: (Boolean) -> Unit = {}, onTest: (SystemSwitch) -> Unit = {}, onRefresh: () -> Unit = {}, onShizuku: () -> Unit = {}) {
    ToolScreen(stringResource(R.string.settings_advanced), onBack, headlineSize = 46.sp, spacing = 10.dp, actions = { RoundButton(D.drawable.ic_sync, stringResource(R.string.check_again), onRefresh) }) {
        Text(stringResource(R.string.advanced_intro), Modifier.padding(horizontal = 4.dp), style = Type.body, color = Tagalong.colors.onSurfaceVariant)
        val sh = ui.statuses[ProviderKind.Shizuku]
        if (ui.loaded && sh == null) Note(stringResource(R.string.play_text), title = stringResource(R.string.play_title))
        if (sh != null) {
            val ready = sh == ProviderStatus.Ready
            Note(
                stringResource(when (sh) { ProviderStatus.Missing -> R.string.sh_missing; ProviderStatus.NotRunning -> R.string.sh_stopped; ProviderStatus.NeedsAccess -> R.string.sh_access; ProviderStatus.TurnedOff -> R.string.sh_stopped; ProviderStatus.Ready -> R.string.sh_ready }),
                title = stringResource(if (ready) R.string.sh_title_ready else R.string.sh_title), tone = if (ready) Tones.mint else Tones.yellow,
            ) {
                when (sh) {
                    ProviderStatus.NeedsAccess -> PillButton(stringResource(R.string.settings_allow), { onAllow(ProviderKind.Shizuku) }, Modifier.padding(top = 10.dp), tone = Tones.onYellow)
                    ProviderStatus.Ready -> Unit
                    else -> PillButton(stringResource(if (sh == ProviderStatus.Missing) R.string.get_shizuku else R.string.open_shizuku), onShizuku, Modifier.padding(top = 10.dp), D.drawable.ic_open_in_new, Tones.onYellow)
                }
            }
            if (!ready) {
                SectionTitle(stringResource(R.string.how_to), Modifier.padding(start = 4.dp, top = 8.dp))
                Segments(listOf(R.string.step1, R.string.step2, R.string.step3, R.string.step4).withIndex().toList()) { (i, t), shape -> ItemRow(stringResource(t), shape, leading = { Text("${i + 1}", style = Type.cardTitle, color = Tagalong.colors.primary) }) }
            }
            val root = ui.statuses[ProviderKind.Root]
            if (root != null) SwitchRow(stringResource(R.string.root), ui.useRoot, onRoot, RoundedCornerShape(24.dp), subtitle = stringResource(when { root == ProviderStatus.Missing && ui.useRoot -> R.string.root_missing; root == ProviderStatus.Ready -> R.string.root_ready; else -> R.string.root_text }), icon = D.drawable.ic_admin_panel_settings)
        }
        SectionTitle(stringResource(R.string.on_this_phone), Modifier.padding(start = 4.dp, top = 8.dp))
        Text(stringResource(R.string.test_text), Modifier.padding(horizontal = 4.dp), style = Type.small, color = Tagalong.colors.onSurfaceVariant)
        Segments(SystemSwitch.entries) { s, shape ->
            val route = ui.routes[s]
            val text = when {
                ui.testing == s -> R.string.testing
                ui.results[s] == SystemControl.TestResult.Works -> R.string.test_works; ui.results[s] == SystemControl.TestResult.OnlyPanel -> R.string.test_panel; ui.results[s] == SystemControl.TestResult.CannotTell -> R.string.test_unknown
                route == null || route == ProviderKind.Panel -> R.string.route_panel; route == ProviderKind.Shizuku -> R.string.route_shizuku; route == ProviderKind.Root -> R.string.route_root; else -> R.string.route_standard
            }
            ItemRow(stringResource(s.title), shape, subtitle = stringResource(text), leading = { RowIcon(s.icon) }, trailing = { if (route != null && route != ProviderKind.Panel) PillButton(stringResource(R.string.settings_test), { onTest(s) }, enabled = ui.testing == null) })
        }
        Note(stringResource(R.string.safety), title = stringResource(R.string.safety_title))
    }
}

data class BackupUi(val lastBackup: Long? = null, val busy: Boolean = false, val leftOut: Int? = null, val saved: Boolean = false, val failed: Boolean = false, val import: ImportResult? = null)

@HiltViewModel
class BackupViewModel @Inject constructor(@ApplicationContext private val context: Context, private val backup: Backup, private val store: SettingsStore) : ViewModel() {
    private val state = MutableStateFlow(BackupUi())
    val ui: StateFlow<BackupUi> = combine(state, store.settings) { s, p -> s.copy(lastBackup = p.lastBackup) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BackupUi())
    private var pending: ByteArray? = null

    fun save(uri: Uri, password: String?) { viewModelScope.launch {
        state.value = BackupUi(busy = true)
        val r = withContext(Dispatchers.IO) { runCatching { backup.export(password).also { b -> context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(b.bytes) } } }.getOrNull() }
        if (r != null) store.update { it.copy(lastBackup = System.currentTimeMillis()) }
        state.value = BackupUi(saved = r != null, failed = r == null, leftOut = r?.dumpsLeftOut)
    } }
    fun read(uri: Uri) { viewModelScope.launch {
        state.value = BackupUi(busy = true)
        pending = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }.getOrNull() }
        open(null)
    } }
    fun open(password: String?) { viewModelScope.launch {
        val bytes = pending
        state.value = BackupUi(busy = true)
        val r = if (bytes == null) ImportResult.NotABackup else backup.import(bytes, password)
        if (r is ImportResult.Done || r == ImportResult.NotABackup) pending = null
        state.value = BackupUi(import = r)
    } }
    fun forget() { pending = null; state.value = BackupUi() }
}

@Composable
fun BackupRoute(vm: BackupViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val nav = LocalNavigator.current
    var password by remember { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { it?.let { u -> vm.save(u, password) } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::read) }
    BackupScreen(ui, { nav.back() }, { p -> password = p; save.launch(if (p == null) "tagalong-backup.json" else "tagalong-backup.locked") }, { open.launch(arrayOf("*/*")) }, vm::open, vm::forget)
}

@Composable
fun BackupScreen(ui: BackupUi, onBack: () -> Unit = {}, onSave: (String?) -> Unit = {}, onRestore: () -> Unit = {}, onPassword: (String) -> Unit = {}, onForget: () -> Unit = {}) {
    var secrets by rememberSaveable { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    val good = !secrets || password.length >= 8
    ToolScreen(
        stringResource(R.string.backup), onBack, headlineSize = 46.sp, subtitle = ui.lastBackup?.let { stringResource(R.string.last_backup, dayAndTimeText(it)) } ?: stringResource(R.string.no_backup),
        bottom = { BigButton(stringResource(R.string.save_backup), { onSave(if (secrets) password else null) }, Modifier.fillMaxWidth(), D.drawable.ic_save, enabled = good && !ui.busy); BigButton(stringResource(R.string.restore_backup), onRestore, Modifier.fillMaxWidth(), D.drawable.ic_upload, Tones.mint, enabled = !ui.busy) },
    ) {
        Text(stringResource(R.string.backup_intro), Modifier.padding(horizontal = 4.dp), style = Type.body, color = Tagalong.colors.onSurfaceVariant)
        SwitchRow(stringResource(R.string.with_secrets), secrets, { secrets = it }, RoundedCornerShape(24.dp), subtitle = stringResource(if (secrets) R.string.with_secrets_on else R.string.with_secrets_off), icon = D.drawable.ic_key)
        if (secrets) { Field(stringResource(R.string.backup_password), password, { password = it }, secret = true, problem = if (password.isNotEmpty() && password.length < 8) stringResource(R.string.eight) else null); Note(stringResource(R.string.no_recovery)) }
        if (ui.busy) AnnouncedText(stringResource(R.string.working))
        if (ui.saved) Note(stringResource(R.string.saved_text) + (ui.leftOut?.takeIf { it > 0 }?.let { " " + pluralStringResource(R.plurals.left_out, it, it) } ?: ""), title = stringResource(R.string.saved_title), tone = Tones.mint)
        if (ui.failed) Note(stringResource(R.string.save_failed), tone = Tones.dangerSoft)
        when (val i = ui.import) {
            is ImportResult.Done -> Note(stringResource(R.string.restored_text, i.tags, i.cards, i.tasks, i.dumps), title = stringResource(R.string.restored_title), tone = Tones.mint)
            ImportResult.NotABackup -> Note(stringResource(R.string.not_backup), tone = Tones.dangerSoft)
            else -> Unit
        }
    }
    if (ui.import == ImportResult.NeedsPassword || ui.import == ImportResult.WrongPassword) {
        var p by remember { mutableStateOf("") }
        ConfirmDialog(stringResource(R.string.locked_backup), stringResource(R.string.locked_backup_text), stringResource(D.string.open), { onPassword(p) }, onForget) { Field(stringResource(R.string.backup_password), p, { p = it }, secret = true, problem = if (ui.import == ImportResult.WrongPassword) stringResource(R.string.wrong_password) else null) }
    }
}
