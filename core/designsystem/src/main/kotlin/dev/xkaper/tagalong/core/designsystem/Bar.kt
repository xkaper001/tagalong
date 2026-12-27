package dev.xkaper.tagalong.core.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.zIndex
import androidx.graphics.shapes.Morph
import kotlinx.coroutines.launch

enum class MainTab(val route: Route, val label: Int, val icon: Int, val form: Form) {
    Scan(Route.Scan, R.string.tab_scan, R.drawable.ic_contactless, Form.Waiting),
    Write(Route.Write, R.string.tab_write, R.drawable.ic_edit_square, Form.Featured),
    Tasks(Route.Tasks, R.string.tab_tasks, R.drawable.ic_bolt, Form.Moment),
    Tools(Route.Tools, R.string.tab_tools, R.drawable.ic_handyman, Form.Expert),
    Library(Route.Library, R.string.tab_library, R.drawable.ic_bookmarks, Form.Inspect),
}

/** The bar looks the same in both themes, so its marker colors do too. */
@Composable
private fun MainTab.tone(): Tone = when (this) {
    MainTab.Scan, MainTab.Tools -> Tone(Tagalong.extra.barMint, Tagalong.extra.codeBackground)
    MainTab.Write, MainTab.Library -> Tones.pink
    MainTab.Tasks -> Tones.yellow
}

/** Position, shape and color of the marker, all driven by springs. */
private class Marker(start: MainTab) {
    val position = Animatable(start.ordinal.toFloat())
    val change = Animatable(1f)
    var from by mutableStateOf(start)
    var to by mutableStateOf(start)
}

@Composable
private fun rememberMarker(selected: MainTab): Marker {
    val marker = remember { Marker(selected) }
    val slide = Tagalong.motion.defaultSpatialSpec<Float>()
    val still = LocalReduceMotion.current
    LaunchedEffect(selected) {
        if (marker.to == selected) return@LaunchedEffect
        marker.from = marker.to
        marker.to = selected
        if (still) { marker.position.snapTo(selected.ordinal.toFloat()); marker.change.snapTo(1f); return@LaunchedEffect }
        marker.change.snapTo(0f)
        launch { marker.position.animateTo(selected.ordinal.toFloat(), slide) }
        marker.change.animateTo(1f, slide)
    }
    return marker
}

/** Labels under icons grow a third at most, so five of them fit next to each other. The icons and spoken names stay. */
@Composable
private fun TabLabel(text: String, style: androidx.compose.ui.text.TextStyle, modifier: Modifier, color: Color, align: TextAlign) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.3f))) { FitText(text, style, modifier.padding(horizontal = 1.dp), color, align = align) }
}

/** Height the content below should keep free: the bar, the raised shape and its margin. */
val BarHeight = 74.dp + 14.dp + 24.dp

/** "Shape shifter": the floating bar whose outline bulges around the active tab. */
@Composable
fun ShapeShifterBar(selected: MainTab, onSelect: (MainTab) -> Unit, modifier: Modifier = Modifier) {
    val marker = rememberMarker(selected)
    val haptics = LocalHaptics.current
    val morph = remember(marker.from, marker.to) { Morph(marker.from.form.polygon, marker.to.form.polygon) }
    val color by animateColorAsState(selected.tone().container, Tagalong.motion.defaultEffectsSpec(), label = "marker")
    val bar = Tagalong.extra.bar
    val mirrored = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    BoxWithConstraints(modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(start = 16.dp, end = 16.dp, bottom = 14.dp).widthIn(max = 560.dp).fillMaxWidth()) {
        val inner = 10.dp
        val slot = (maxWidth - inner * 2) / MainTab.entries.size
        Box(
            Modifier.fillMaxWidth().height(74.dp).drawBehind {
                val steps = if (mirrored) MainTab.entries.lastIndex - marker.position.value else marker.position.value
                val center = Offset(inner.toPx() + slot.toPx() * (steps + 0.5f), 10.5.dp.toPx())
                val p = marker.change.value.coerceIn(0f, 1.12f)
                drawMorph(morph, p, bar, center, 98.dp.toPx())
                drawRoundRect(bar, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2))
                drawMorph(morph, p, color, center, 70.dp.toPx())
            },
        ) {
            Row(Modifier.fillMaxSize().padding(horizontal = inner).selectableGroup()) {
                MainTab.entries.forEach { tab ->
                    val on = tab == selected
                    val lift by animateFloatAsState(if (on) 1f else 0f, Tagalong.motion.defaultSpatialSpec(), label = "lift")
                    Column(
                        Modifier.weight(1f).fillMaxHeight().selectable(on, remember { MutableInteractionSource() }, null, role = Role.Tab) { if (!on) haptics.tick(); onSelect(tab) },
                        Arrangement.Top, Alignment.CenterHorizontally,
                    ) {
                        Symbol(tab.icon, Modifier.padding(top = 13.dp).size(24.dp).graphicsLayer { translationY = -14.5.dp.toPx() * lift; scaleX = 1f + 0.15f * lift; scaleY = scaleX }, tint = if (on) tab.tone().content else Tagalong.extra.onBarQuiet)
                        TabLabel(stringResource(tab.label), Type.bar, Modifier.padding(top = 10.dp).fillMaxWidth(), if (on) Tagalong.extra.onBar else Tagalong.extra.onBarQuiet, align = TextAlign.Center)
                    }
                }
            }
        }
    }
}

/** The same bar standing up, for wide windows. */
@Composable
fun ShapeShifterRail(selected: MainTab, onSelect: (MainTab) -> Unit, onScan: () -> Unit, modifier: Modifier = Modifier) {
    val marker = rememberMarker(selected)
    val haptics = LocalHaptics.current
    val morph = remember(marker.from, marker.to) { Morph(marker.from.form.polygon, marker.to.form.polygon) }
    val color by animateColorAsState(selected.tone().container, Tagalong.motion.defaultEffectsSpec(), label = "marker")
    val bar = Tagalong.extra.bar
    val mirrored = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    BoxWithConstraints(modifier.fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical)).padding(start = 16.dp, top = 16.dp, bottom = 16.dp).width(92.dp)) {
        val tall = maxHeight >= 560.dp
        val slot = min(92.dp, (maxHeight - 28.dp - if (tall) 118.dp else 0.dp) / MainTab.entries.size)
        val scale = (slot / 92.dp).coerceIn(0.55f, 1f)
        Column(Modifier.width(78.dp), Arrangement.spacedBy(40.dp)) {
            if (tall) {
                val label = stringResource(R.string.scan_a_tag)
                val tone = Tones.mint
                Surface(onScan, Modifier.size(78.dp).semantics { contentDescription = label; role = Role.Button }, shape = RoundedCornerShape(28.dp), color = tone.container, contentColor = tone.content) {
                    Box(contentAlignment = Alignment.Center) { Symbol(R.drawable.ic_contactless, Modifier.size(36.dp)) }
                }
            }
            Box(
                Modifier.width(78.dp).height(slot * MainTab.entries.size + 28.dp).drawBehind {
                    val x = 51.dp.toPx()
                    val center = Offset(if (mirrored) size.width - x else x, 14.dp.toPx() + slot.toPx() * marker.position.value + 34.dp.toPx() * scale)
                    val p = marker.change.value.coerceIn(0f, 1.12f)
                    drawMorph(morph, p, bar, center, 98.dp.toPx() * scale)
                    drawRoundRect(bar, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width / 2))
                    drawMorph(morph, p, color, center, 68.dp.toPx() * scale)
                },
            ) {
                Column(Modifier.fillMaxSize().padding(vertical = 14.dp).selectableGroup()) {
                    MainTab.entries.forEach { tab ->
                        val on = tab == selected
                        val lift by animateFloatAsState(if (on) 1f else 0f, Tagalong.motion.defaultSpatialSpec(), label = "lift")
                        Box(Modifier.fillMaxWidth().height(slot).selectable(on, remember { MutableInteractionSource() }, null, role = Role.Tab) { if (!on) haptics.tick(); onSelect(tab) }) {
                            Symbol(tab.icon, Modifier.offset(y = 34.dp * scale - 12.dp).align(Alignment.TopCenter).size(24.dp).graphicsLayer { translationX = (if (mirrored) -12 else 12).dp.toPx() * lift; scaleX = 1f + 0.15f * lift; scaleY = scaleX }, tint = if (on) tab.tone().content else Tagalong.extra.onBarQuiet)
                            TabLabel(stringResource(tab.label), Type.bar.copy(textAlign = TextAlign.Center), Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp * scale), if (on) Tagalong.extra.onBar else Tagalong.extra.onBarQuiet, align = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}
