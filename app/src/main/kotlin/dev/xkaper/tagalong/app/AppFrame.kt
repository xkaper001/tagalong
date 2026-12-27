package dev.xkaper.tagalong.app

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.runtime.serialization.NavBackStackSerializer
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.ui.NavDisplay
import dev.xkaper.tagalong.core.analytics.Analytics
import dev.xkaper.tagalong.core.data.ScanDesk
import dev.xkaper.tagalong.core.data.ScanMode
import dev.xkaper.tagalong.core.data.SettingsStore
import dev.xkaper.tagalong.core.designsystem.*
import dev.xkaper.tagalong.core.ndef.FieldId
import dev.xkaper.tagalong.core.ndef.RecordCodec
import dev.xkaper.tagalong.core.ndef.RecordType
import dev.xkaper.tagalong.core.ndef.UriRecord
import dev.xkaper.tagalong.core.nfc.*
import dev.xkaper.tagalong.feature.card.*
import dev.xkaper.tagalong.feature.library.LibraryRoute
import dev.xkaper.tagalong.feature.scan.*
import dev.xkaper.tagalong.feature.settings.*
import dev.xkaper.tagalong.feature.tag.*
import dev.xkaper.tagalong.feature.tasks.*
import dev.xkaper.tagalong.feature.tools.*
import dev.xkaper.tagalong.feature.write.*
import kotlinx.coroutines.flow.distinctUntilChanged

/** Moves through the screens. The first entry is always one of the five main ones. */
class AppNavigator(val stack: NavBackStack<Route>) : Navigator {
    /** A tag beside its list swaps in place instead of piling up. */
    var sideBySide = false

    val tab: MainTab get() = stack.asReversed().firstNotNullOfOrNull { r -> MainTab.entries.firstOrNull { it.route == r } } ?: MainTab.Scan
    val top: Route get() = stack.last()

    override fun open(route: Route) {
        if (route == top) return
        val main = MainTab.entries.firstOrNull { it.route == route }
        when {
            main != null -> select(main)
            sideBySide && route is Route.Tag && top is Route.Tag -> stack[stack.lastIndex] = route
            else -> stack.add(route)
        }
    }
    override fun replace(route: Route) { if (stack.size > 1) stack[stack.lastIndex] = route else stack.add(route) }
    override fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }

    /** Back from any main screen goes to Scan first, then out of the app. */
    fun select(tab: MainTab) {
        if (stack.last() == tab.route) return
        val wanted = if (tab == MainTab.Scan) listOf(Route.Scan) else listOf(Route.Scan, tab.route)
        stack.clear(); stack.addAll(wanted)
    }

    /** The tag that was just read replaces the waiting screen, and an older tag below it. So does its [task], when the last touch ran the same one. */
    fun showTag(task: String? = null) {
        if (top == Route.Touch) back()
        if (task != null && (top as? Route.RunTask)?.source == task) back()
        if (top is Route.Tag) back()
        stack.add(Route.Tag())
    }
}

@Composable
fun AppFrame(bench: TagWorkbench, desk: ScanDesk, settings: SettingsStore, opener: RecordOpener, analytics: Analytics, /** A task to show, from its notification. */ asked: String? = null, onAsked: () -> Unit = {}) {
    val stack = rememberSerializable(serializer = NavBackStackSerializer(Route.serializer())) { NavBackStack<Route>(Route.Scan) }
    val nav = remember(stack) { AppNavigator(stack) }
    LaunchedEffect(nav, analytics) { snapshotFlow { nav.top.screenName }.distinctUntilChanged().collect(analytics::screen) }
    CompositionLocalProvider(LocalNavigator provides nav) {
        TagEvents(nav, bench, settings, opener)
        LaunchedEffect(asked) {
            if (asked == null) return@LaunchedEffect
            if (nav.top is Route.RunTask) nav.back()
            nav.open(Route.RunTask("live:$asked", System.currentTimeMillis()))
            onAsked()
        }
        Shell(nav, onScan = { bench.start(desk.readJob()); nav.open(Route.Touch) }) { route -> Place(route) }
    }
}

/** Opens the right screen for what happens with a tag, whichever screen is open. */
@Composable
private fun TagEvents(nav: AppNavigator, bench: TagWorkbench, settings: SettingsStore, opener: RecordOpener) {
    LaunchedEffect(nav, bench) {
        bench.state.collect { state ->
            when (state) {
                is BenchState.Working, is BenchState.Interrupted, is BenchState.Failed -> {
                    val job = when (state) { is BenchState.Working -> state.job; is BenchState.Interrupted -> state.job; is BenchState.Failed -> state.job }
                    val many = settings.now().scanMode == ScanMode.Many && nav.top == Route.Scan && state is BenchState.Working
                    if (job.kind == JobKind.Read && nav.top != Route.Touch && !many) nav.open(Route.Touch)
                }
                is BenchState.Done -> {
                    if (state.job.kind in quietKinds) { if (nav.top == Route.Touch) nav.back(); return@collect }
                    if (state.job.kind != JobKind.Read) return@collect
                    val s = settings.now()
                    if (s.scanMode == ScanMode.Many && nav.tab == MainTab.Scan) { if (nav.top == Route.Touch) nav.back(); return@collect }
                    val snapshot = state.result as? TagSnapshot
                    val records = snapshot?.records.orEmpty()
                    val drafts = records.mapNotNull { r -> RecordCodec.decode(r)?.let { it to r } }
                    val task = drafts.firstOrNull { it.first.type == RecordType.Task }?.first?.get(FieldId.TaskJson)?.let { "tap:$it" }
                    nav.showTag(task)
                    if (task != null) nav.open(Route.RunTask(task, snapshot?.readAt ?: 0))
                    // Only plain web links, only the first record, and only when the user switched it on.
                    else if (s.openLinks) drafts.firstOrNull()?.takeIf { (_, r) -> records.first() === r && UriRecord.decode(r)?.startsWith("https://", true) == true }?.let { (d, r) -> opener.open(d, r) }
                }
                else -> Unit
            }
        }
    }
}

/** Main screens get the bar, or the rail on a wide window. Everything else fills the space. */
@Composable
fun Shell(nav: AppNavigator, onScan: () -> Unit = {}, place: @Composable (Route) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Tagalong.colors.surface)) {
        val rail = maxWidth >= 600.dp
        val two = maxWidth >= 840.dp
        SideEffect { nav.sideBySide = two }
        val onTab = MainTab.entries.any { it.route == nav.top }
        val withRail = rail && nav.top.let { it != Route.Touch && it != Route.Console && it != Route.QrCamera }
        Row(Modifier.fillMaxSize()) {
            if (withRail) ShapeShifterRail(nav.tab, nav::select, onScan, Modifier.zIndex(1f))
            Box(Modifier.weight(1f).fillMaxHeight()) {
                CompositionLocalProvider(LocalBarSpace provides if (rail) 0.dp else BarHeight, LocalOpenTag provides if (two) nav.top as? Route.Tag else null) { Places(nav, two, place) }
                if (!rail) androidx.compose.animation.AnimatedVisibility(onTab, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) { ShapeShifterBar(nav.tab, nav::select) }
            }
        }
    }
}

@Composable
private fun Places(nav: AppNavigator, two: Boolean, place: @Composable (Route) -> Unit) {
    val still = LocalReduceMotion.current
    val slide = Tagalong.motion.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
    val fade = Tagalong.motion.fastEffectsSpec<Float>()
    fun move(sign: Int): ContentTransform = if (still) EnterTransition.None togetherWith ExitTransition.None else (slideInHorizontally(slide) { it / 6 * sign } + fadeIn(fade)) togetherWith (slideOutHorizontally(slide) { -it / 10 * sign } + fadeOut(fade))
    NavDisplay(
        nav.stack, Modifier.fillMaxSize(), onBack = nav::back,
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
        sceneStrategies = if (two) listOf(SideBySide(), SinglePaneSceneStrategy()) else listOf(SinglePaneSceneStrategy()),
        transitionSpec = { move(1) }, popTransitionSpec = { move(-1) }, predictivePopTransitionSpec = { move(-1) },
    ) { route ->
        val bar = MainTab.entries.any { it.route == route }
        NavEntry(route, metadata = if (bar) mapOf(MAIN to true) else if (route is Route.Tag) mapOf(BESIDE to true) else emptyMap()) {
            CompositionLocalProvider(LocalBarSpace provides if (bar) LocalBarSpace.current else 0.dp) { place(route) }
        }
    }
}

private const val MAIN = "main"
private const val BESIDE = "beside"

/** On wide windows a tag stands next to the list it came from. */
private class SideBySide : SceneStrategy<Route> {
    override fun SceneStrategyScope<Route>.calculateScene(entries: List<NavEntry<Route>>): Scene<Route>? {
        val detail = entries.lastOrNull()?.takeIf { BESIDE in it.metadata } ?: return null
        val list = entries.getOrNull(entries.lastIndex - 1)?.takeIf { MAIN in it.metadata } ?: return null
        return Pair(list, detail, entries.dropLast(1))
    }

    private data class Pair(val list: NavEntry<Route>, val detail: NavEntry<Route>, override val previousEntries: List<NavEntry<Route>>) : Scene<Route> {
        override val key: Any = list.contentKey
        override val entries = listOf(list, detail)
        override val content: @Composable () -> Unit = {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.widthIn(min = 300.dp).fillMaxWidth(0.35f).fillMaxHeight()) { list.Content() }
                Box(Modifier.weight(1f).fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End)).padding(top = 16.dp, end = 16.dp, bottom = 16.dp).clip(RoundedCornerShape(44.dp)).background(Tagalong.colors.surfaceContainer)) {
                    CompositionLocalProvider(LocalInPane provides true) { detail.Content() }
                }
            }
        }
    }
}

@Composable
private fun Place(route: Route) = when (route) {
    Route.Scan -> ScanRoute(); Route.Write -> WriteRoute(); Route.Tasks -> TasksRoute(); Route.Tools -> ToolsRoute(); Route.Library -> LibraryRoute()
    is Route.Tag -> TagRoute(route.savedId, route.historyId)
    Route.Touch -> TouchRoute()
    is Route.Compose -> ComposeRoute(route.add)
    Route.Memory -> MemoryRoute(); Route.EditBytes -> EditBytesRoute()
    is Route.TaskBuilder -> TaskBuilderRoute(route.id, route.action); is Route.RunTask -> RunTaskRoute(route.source)
    Route.Card -> CardRoute(); is Route.EditCard -> EditCardRoute(route.id)
    Route.Settings -> SettingsRoute(); Route.Advanced -> AdvancedRoute(); Route.Backup -> BackupRoute(); Route.Licenses -> LicensesRoute()
    Route.Copy -> CopyRoute(); Route.WriteMany -> WriteManyRoute(); is Route.Erase -> EraseRoute(route.mode)
    is Route.Qr -> QrRoute(route.toTag); Route.QrCamera -> QrCameraRoute(); Route.Compare -> CompareRoute()
    Route.ChipCheck -> ChipCheckRoute(); Route.TapCounter -> TapCounterRoute(); Route.SaveDump -> SaveDumpRoute(); Route.Restore -> RestoreRoute()
    Route.Transit -> TransitRoute(); Route.Antenna -> AntennaRoute(); is Route.Protect -> ProtectRoute(route.part); Route.Keys -> KeysRoute()
    Route.Console -> ConsoleRoute(); Route.LinkMirror -> LinkMirrorRoute(); Route.Webhook -> WebhookRoute()
}
