package dev.xkaper.tagalong.core.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Container and content color, used together so contrast is decided once. */
data class Tone(val container: Color, val content: Color)

object Tones {
    val primary @Composable get() = Tone(Tagalong.colors.primary, Tagalong.colors.onPrimary)
    val mint @Composable get() = Tone(Tagalong.colors.primaryContainer, Tagalong.colors.onPrimaryContainer)
    val yellow @Composable get() = Tone(Tagalong.colors.secondaryContainer, Tagalong.colors.onSecondaryContainer)
    val pink @Composable get() = Tone(Tagalong.colors.tertiaryContainer, Tagalong.colors.onTertiaryContainer)
    val quiet @Composable get() = Tone(Tagalong.colors.surfaceContainerHigh, Tagalong.colors.onSurface)
    val row @Composable get() = Tone(Tagalong.extra.row, Tagalong.colors.onSurface)
    /** The dark green that stays dark in both themes. */
    val green @Composable get() = Tone(Tagalong.extra.bar, Tagalong.extra.onBar)
    val danger @Composable get() = Tone(Tagalong.colors.error, Tagalong.colors.onError)
    val dangerSoft @Composable get() = Tone(Tagalong.colors.errorContainer, Tagalong.colors.onErrorContainer)
    val onYellow @Composable get() = Tone(Tagalong.colors.onSecondaryContainer, Tagalong.colors.secondaryContainer)
    val onPink @Composable get() = Tone(Tagalong.colors.onTertiaryContainer, Tagalong.colors.tertiaryContainer)
    val onMint @Composable get() = Tone(Tagalong.colors.onPrimaryContainer, Tagalong.colors.primaryContainer)
}

/** Corners soften while a finger is down. */
@Composable
private fun pressedCorner(rest: Dp, source: MutableInteractionSource): Shape {
    val pressed by source.collectIsPressedAsState()
    val corner by animateDpAsState(if (pressed) minOf(rest, 18.dp) else rest, Tagalong.motion.fastSpatialSpec(), label = "corner")
    return RoundedCornerShape(corner.coerceAtLeast(0.dp))
}

/** The wide button at the bottom of a screen. */
@Composable
fun BigButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: Int? = null, tone: Tone = Tones.primary, enabled: Boolean = true, corner: Dp = 40.dp, minHeight: Dp = 66.dp) {
    val source = remember { MutableInteractionSource() }
    Surface(
        onClick, modifier.semantics { role = Role.Button }, enabled, pressedCorner(corner, source),
        if (enabled) tone.container else Tagalong.colors.surfaceContainerHigh, if (enabled) tone.content else Tagalong.colors.onSurfaceVariant, interactionSource = source,
    ) {
        Row(Modifier.heightIn(min = minHeight).padding(horizontal = 18.dp, vertical = 10.dp), Arrangement.Center, Alignment.CenterVertically) {
            if (icon != null) { Symbol(icon, Modifier.size(24.dp)); Spacer(Modifier.width(12.dp)) }
            Text(text, style = Type.button, textAlign = TextAlign.Center)
        }
    }
}

/** A smaller button that sits next to a [BigButton]. */
@Composable
fun SideButton(icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tone: Tone = Tones.mint, enabled: Boolean = true, size: Dp = 66.dp) {
    val source = remember { MutableInteractionSource() }
    Surface(onClick, modifier.semantics { contentDescription = label; role = Role.Button }, enabled, pressedCorner(24.dp, source), tone.container, tone.content, interactionSource = source) {
        Box(Modifier.size(size), Alignment.Center) { Symbol(icon, Modifier.size(26.dp)) }
    }
}

/** Round button for the top of a screen. */
@Composable
fun RoundButton(icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tone: Tone = Tones.quiet, enabled: Boolean = true) {
    Surface(onClick, modifier.semantics { contentDescription = label; role = Role.Button }, enabled, CircleShape, tone.container, tone.content) {
        Box(Modifier.size(48.dp), Alignment.Center) { Symbol(icon, Modifier.size(24.dp)) }
    }
}

/** An icon button without a background, for the end of a row. */
@Composable
fun PlainIconButton(icon: Int, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Surface(onClick, modifier.semantics { contentDescription = label; role = Role.Button }, enabled, CircleShape, Color.Transparent, LocalContentColor.current) {
        Box(Modifier.size(48.dp), Alignment.Center) { Symbol(icon, Modifier.size(23.dp)) }
    }
}

@Composable
fun PillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: Int? = null, tone: Tone = Tones.quiet, enabled: Boolean = true) {
    val source = remember { MutableInteractionSource() }
    Surface(onClick, modifier.semantics { role = Role.Button }, enabled, pressedCorner(26.dp, source), tone.container, tone.content, interactionSource = source) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 8.dp), Arrangement.Center, Alignment.CenterVertically) {
            if (icon != null) { Symbol(icon, Modifier.size(22.dp)); Spacer(Modifier.width(9.dp)) }
            Text(text, style = Type.label)
        }
    }
}

/** Buttons at the bottom, side by side while they fit. The first one takes the space that is left. */
@Composable
fun ButtonRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier.fillMaxWidth()) { measurables, constraints ->
        val gap = 8.dp.roundToPx()
        val width = constraints.maxWidth
        val wanted = measurables.map { it.maxIntrinsicWidth(constraints.maxHeight).coerceAtMost(width) }
        val total = wanted.sum() + gap * (measurables.size - 1)
        if (total <= width) {
            val height = measurables.indices.maxOfOrNull { measurables[it].minIntrinsicHeight(wanted[it]) } ?: 0
            val placeables = measurables.mapIndexed { i, m ->
                val w = wanted[i] + if (i == 0) width - total else 0
                m.measure(androidx.compose.ui.unit.Constraints(w, w, height, height.coerceAtLeast(constraints.minHeight)))
            }
            layout(width, height) { var x = 0; placeables.forEach { it.placeRelative(x, 0); x += it.width + gap } }
        } else {
            val placeables = measurables.map { it.measure(androidx.compose.ui.unit.Constraints(width, width)) }
            layout(width, placeables.sumOf { it.height } + gap * (placeables.size - 1)) { var y = 0; placeables.forEach { it.placeRelative(0, y); y += it.height + gap } }
        }
    }
}

/**
 * Connected buttons: 3 dp gaps, 8 dp inner corners, and the selected one is a full pill.
 * When large text does not fit side by side they stack.
 */
@Composable
fun ConnectedButtons(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, icons: List<Int>? = null, enabled: Boolean = true) {
    val haptics = LocalHaptics.current
    var stacked by remember { mutableStateOf(false) }
    Layout({
        options.forEachIndexed { i, text ->
            val on = i == selected
            val spec = Tagalong.motion.fastSpatialSpec<Dp>()
            @Composable fun corner(outer: Boolean) = animateDpAsState(if (on || outer) 25.dp else 8.dp, spec, label = "corner").value.coerceAtLeast(0.dp)
            val first = i == 0; val last = i == options.lastIndex
            val shape = if (stacked) RoundedCornerShape(corner(first), corner(first), corner(last), corner(last))
            else RoundedCornerShape(topStart = corner(first), bottomStart = corner(first), topEnd = corner(last), bottomEnd = corner(last))
            val back by animateColorAsState(if (on) Tagalong.colors.primary else Tagalong.colors.surfaceContainerHigh, Tagalong.motion.fastEffectsSpec(), label = "back")
            val front by animateColorAsState(if (on) Tagalong.colors.onPrimary else Tagalong.colors.onSurface, Tagalong.motion.fastEffectsSpec(), label = "front")
            Box(
                Modifier.clip(shape).background(back).selectable(on, enabled = enabled, role = Role.RadioButton) { if (!on) haptics.tick(); onSelect(i) }.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                Alignment.Center,
            ) {
                CompositionLocalProvider(LocalContentColor provides front) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        icons?.getOrNull(i)?.let { Symbol(it, Modifier.size(20.dp)); Spacer(Modifier.width(7.dp)) }
                        Text(text, style = Type.label, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }, modifier.fillMaxWidth().selectableGroup()) { measurables, constraints ->
        val gap = 3.dp.roundToPx()
        val width = constraints.maxWidth
        val wanted = measurables.map { it.maxIntrinsicWidth(androidx.compose.ui.unit.Constraints.Infinity) }
        val spare = width - wanted.sum() - gap * (measurables.size - 1)
        stacked = spare < 0
        if (spare >= 0) {
            val each = spare / measurables.size
            val placeables = measurables.mapIndexed { i, m ->
                val w = wanted[i] + each + if (i == measurables.lastIndex) spare - each * measurables.size else 0
                m.measure(androidx.compose.ui.unit.Constraints.fixedWidth(w))
            }
            layout(width, placeables.maxOf { it.height }) { var x = 0; placeables.forEach { it.placeRelative(x, 0); x += it.width + gap } }
        } else {
            val placeables = measurables.map { it.measure(androidx.compose.ui.unit.Constraints.fixedWidth(width)) }
            layout(width, placeables.sumOf { it.height } + gap * (placeables.size - 1)) { var y = 0; placeables.forEach { it.placeRelative(0, y); y += it.height + gap } }
        }
    }
}

/**
 * For things that cannot be undone. A finger has to stay down until the bar is full.
 * TalkBack, keyboards and switch access get a dialog that asks clearly instead.
 */
@Composable
fun HoldButton(text: String, dialogTitle: String, dialogText: String, dialogConfirm: String, onConfirm: () -> Unit, modifier: Modifier = Modifier, icon: Int? = null, enabled: Boolean = true) {
    val fill = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHaptics.current
    var asking by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf(false) }
    val tone = Tones.danger
    val shade = Tagalong.colors.onError.copy(alpha = 0.28f)
    val keepHolding = stringResource(R.string.hold_hint)
    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(if (enabled) tone.container else Tagalong.colors.surfaceContainerHigh)
            .drawWithContent { drawRect(shade, size = Size(size.width * fill.value, size.height)); drawContent() }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(onPress = {
                    hint = false
                    haptics.build(HOLD_MILLIS)
                    // Real time, also when animations are switched off. Otherwise a single tap would be enough.
                    val job = scope.launch(RealTime) {
                        try { fill.animateTo(1f, tween(HOLD_MILLIS, easing = LinearEasing)) } catch (e: CancellationException) { haptics.stop(); throw e }
                        haptics.strike()
                        onConfirm()
                        fill.snapTo(0f)
                    }
                    val released = tryAwaitRelease()
                    if (fill.value < 1f && job.isActive) { job.cancel(); hint = released; scope.launch { fill.animateTo(0f) } }
                })
            }
            .semantics(mergeDescendants = true) { role = Role.Button; if (enabled) onClick(dialogConfirm) { asking = true; true } }
            .heightIn(min = 60.dp).padding(horizontal = 18.dp, vertical = 10.dp),
        Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides if (enabled) tone.content else Tagalong.colors.onSurfaceVariant) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) { Symbol(icon, Modifier.size(24.dp)); Spacer(Modifier.width(12.dp)) }
                Text(if (hint) keepHolding else text, style = Type.button, textAlign = TextAlign.Center)
            }
        }
    }
    if (asking) ConfirmDialog(dialogTitle, dialogText, dialogConfirm, { asking = false; onConfirm() }, { asking = false }, danger = true)
}

private const val HOLD_MILLIS = 1600
private object RealTime : MotionDurationScale { override val scaleFactor = 1f }
