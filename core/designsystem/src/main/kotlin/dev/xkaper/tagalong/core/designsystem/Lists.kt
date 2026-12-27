package dev.xkaper.tagalong.core.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Segmented list corners: 24 dp outside, 6 dp between neighbours. */
fun segmentShape(index: Int, count: Int, outer: Dp = 24.dp, inner: Dp = 6.dp): Shape {
    val top = if (index == 0) outer else inner
    val bottom = if (index == count - 1) outer else inner
    return RoundedCornerShape(top, top, bottom, bottom)
}

@Composable
fun <T> Segments(items: List<T>, modifier: Modifier = Modifier, item: @Composable (T, Shape) -> Unit) {
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(3.dp)) { items.forEachIndexed { i, x -> item(x, segmentShape(i, items.size)) } }
}

/** An icon on its meaning shape. */
@Composable
fun Badge(form: Form, icon: Int, tone: Tone, modifier: Modifier = Modifier, size: Dp = 46.dp, iconSize: Dp = size * 0.5f) {
    FormBox(form, tone.container, modifier.size(size)) { Symbol(icon, Modifier.size(iconSize), tint = tone.content) }
}

@Composable
fun ItemRow(
    title: String, shape: Shape, modifier: Modifier = Modifier, subtitle: String? = null, onClick: (() -> Unit)? = null, onClickLabel: String? = null,
    tone: Tone = Tones.row, leading: (@Composable () -> Unit)? = null, trailing: (@Composable RowScope.() -> Unit)? = null, subtitleFirst: Boolean = false,
) {
    val quiet = if (tone == Tones.row) Tagalong.colors.onSurfaceVariant else tone.content
    CompositionLocalProvider(LocalContentColor provides tone.content) {
        Row(
            modifier.fillMaxWidth().clip(shape).background(tone.container)
                .then(if (onClick != null) Modifier.clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick) else Modifier.semantics(mergeDescendants = true) {})
                .heightIn(min = 66.dp).padding(start = 16.dp, end = 14.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) { Box(Modifier.widthIn(min = 28.dp), Alignment.Center) { leading() }; Spacer(Modifier.width(14.dp)) }
            Column(Modifier.weight(1f)) {
                if (subtitleFirst && !subtitle.isNullOrEmpty()) Text(subtitle, style = Type.small, color = quiet)
                Text(title, style = if (subtitleFirst) Type.item.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold) else Type.item)
                if (!subtitleFirst && !subtitle.isNullOrEmpty()) Text(subtitle, style = Type.small, color = quiet)
            }
            if (trailing != null) { Spacer(Modifier.width(8.dp)); trailing() }
        }
    }
}

/** A plain icon in front of a row. */
@Composable
fun RowIcon(icon: Int) = Symbol(icon, Modifier.size(25.dp))

@Composable
fun Chevron() = Symbol(R.drawable.ic_chevron_right, Modifier.size(24.dp))

/** The switch from the pictures. The row around it carries the label and the tap. */
@Composable
fun SwitchArt(on: Boolean, enabled: Boolean = true, track: Color = if (on) Tagalong.colors.primary else Tagalong.colors.surfaceContainerHigh, thumb: Color = if (on) Tagalong.colors.onPrimary else Tagalong.colors.outline, check: Boolean = false, outline: Color? = null) {
    val x by animateDpAsState(if (on) 26.dp else 4.dp, Tagalong.motion.fastSpatialSpec(), label = "thumb")
    val back by animateColorAsState(track, Tagalong.motion.fastEffectsSpec(), label = "track")
    Box(
        Modifier.size(56.dp, 34.dp).clip(CircleShape).background(if (enabled) back else back.copy(alpha = 0.4f))
            .then(if (outline != null) Modifier.border(2.dp, outline, CircleShape) else Modifier)
            .then(if (!on && outline == null) Modifier.border(1.5.dp, Tagalong.colors.outline.copy(alpha = 0.55f), CircleShape) else Modifier),
        Alignment.CenterStart,
    ) {
        FormBox(if (check) Form.Everyday else Form.Rounded, Color.Transparent, Modifier.offset(x = x).size(26.dp)) {
            if (check && on) FormBox(Form.Everyday, thumb, Modifier.size(28.dp)) { Symbol(R.drawable.ic_check, Modifier.size(16.dp), tint = track) }
            else Box(Modifier.size(26.dp).background(thumb, CircleShape))
        }
    }
}

@Composable
fun SwitchRow(
    title: String, on: Boolean, onChange: (Boolean) -> Unit, shape: Shape, modifier: Modifier = Modifier, subtitle: String? = null, icon: Int? = null,
    tone: Tone = Tones.row, enabled: Boolean = true, art: @Composable () -> Unit = { SwitchArt(on, enabled) },
) {
    val haptics = LocalHaptics.current
    CompositionLocalProvider(LocalContentColor provides tone.content) {
        Row(
            modifier.fillMaxWidth().clip(shape).background(tone.container).toggleable(on, enabled = enabled, role = Role.Switch) { haptics.tick(); onChange(it) }
                .heightIn(min = 66.dp).padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) { Box(Modifier.width(26.dp), Alignment.Center) { RowIcon(icon) }; Spacer(Modifier.width(14.dp)) } else Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = Type.item)
                if (subtitle != null) Text(subtitle, style = Type.small, color = if (tone.container == Tagalong.extra.row) Tagalong.colors.onSurfaceVariant else tone.content)
            }
            Spacer(Modifier.width(12.dp))
            art()
        }
    }
}

/** A text field drawn as a card: small label on top, big value below. */
@Composable
fun Field(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(24.dp),
    secret: Boolean = false, keyboard: KeyboardType = KeyboardType.Text, singleLine: Boolean = true, problem: String? = null, placeholder: String? = null,
    style: TextStyle = Type.item.copy(fontSize = Type.button.fontSize, lineHeight = Type.button.lineHeight), enabled: Boolean = true,
    keyboardOptions: KeyboardOptions? = null, trailing: (@Composable () -> Unit)? = null,
) {
    var shown by rememberSaveable { mutableStateOf(false) }
    val color = Tagalong.colors.onSurface
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clip(shape).background(Tagalong.extra.row)
                .then(if (problem != null) Modifier.border(2.dp, Tagalong.colors.error, shape) else Modifier)
                .heightIn(min = 64.dp).padding(start = 18.dp, end = 8.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, Modifier.clearAndSetSemantics {}, style = Type.small, color = Tagalong.colors.onSurfaceVariant)
                BasicTextField(
                    value, onChange, Modifier.fillMaxWidth().heightIn(min = 30.dp).semantics { contentDescription = label; if (problem != null) error(problem) },
                    enabled = enabled, textStyle = style.copy(color = color), singleLine = singleLine, cursorBrush = SolidColor(Tagalong.colors.primary),
                    keyboardOptions = keyboardOptions ?: KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else keyboard, autoCorrectEnabled = if (secret) false else null),
                    visualTransformation = if (secret && !shown) PasswordVisualTransformation() else VisualTransformation.None,
                    decorationBox = { inner -> Box { if (value.isEmpty() && placeholder != null) Text(placeholder, style = style, color = Tagalong.colors.onSurfaceVariant); inner() } },
                )
            }
            if (secret) PlainIconButton(if (shown) R.drawable.ic_visibility_off else R.drawable.ic_visibility, stringResource(if (shown) R.string.hide else R.string.show), { shown = !shown })
            trailing?.invoke()
        }
        if (problem != null) Text(problem, Modifier.padding(start = 18.dp, top = 4.dp), style = Type.small, color = Tagalong.colors.error)
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().clip(CircleShape).background(Tagalong.colors.surfaceContainerHigh).heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Symbol(R.drawable.ic_search, Modifier.size(24.dp), tint = Tagalong.colors.onSurface)
        Spacer(Modifier.width(14.dp))
        BasicTextField(
            value, onChange, Modifier.weight(1f).semantics { contentDescription = placeholder }, singleLine = true, textStyle = Type.lead.copy(color = Tagalong.colors.onSurface), cursorBrush = SolidColor(Tagalong.colors.primary),
            decorationBox = { inner -> Box(contentAlignment = Alignment.CenterStart) { if (value.isEmpty()) Text(placeholder, style = Type.lead, color = Tagalong.colors.onSurfaceVariant); inner() } },
        )
        if (value.isNotEmpty()) PlainIconButton(R.drawable.ic_close, stringResource(R.string.clear), { onChange("") })
    }
}

@Composable
fun Note(text: String, modifier: Modifier = Modifier, title: String? = null, tone: Tone = Tone(Tagalong.colors.surfaceContainer, Tagalong.colors.onSurface), action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(tone.container).padding(horizontal = 20.dp, vertical = 14.dp)) {
        if (title != null) Text(title, style = Type.item, color = tone.content)
        Text(text, style = Type.small.copy(fontSize = Type.label.fontSize, lineHeight = Type.label.lineHeight), color = if (tone.container == Tagalong.colors.surfaceContainer) Tagalong.colors.onSurfaceVariant else tone.content)
        action?.invoke()
    }
}

/** Wavy where something is used or done, flat for the rest. */
@Composable
fun WavyBar(progress: Float, modifier: Modifier = Modifier, color: Color = Tagalong.colors.primary, track: Color = Tagalong.colors.surfaceContainerHigh, moving: Boolean = false) {
    val px = with(LocalDensity.current) { Stroke(6.dp.toPx(), cap = StrokeCap.Round) }
    LinearWavyProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) }, modifier = modifier.fillMaxWidth().heightIn(min = 14.dp), color = color, trackColor = track, stroke = px, trackStroke = px,
        gapSize = 6.dp, stopSize = 0.dp, amplitude = { if (it <= 0f) 0f else 1f }, wavelength = 30.dp, waveSpeed = if (moving && !LocalReduceMotion.current) 30.dp else 0.dp,
    )
}

/** For screens or lists that have nothing to show yet. */
@Composable
fun EmptyState(icon: Int, title: String, text: String, modifier: Modifier = Modifier, form: Form = Form.Waiting, tone: Tone = Tones.yellow, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(vertical = 20.dp, horizontal = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        Badge(form, icon, tone, size = 132.dp, iconSize = 54.dp)
        FitText(title, Type.headline(androidx.compose.ui.unit.TextUnit(30f, androidx.compose.ui.unit.TextUnitType.Sp)), maxLines = 2, color = Tagalong.colors.onSurface, align = androidx.compose.ui.text.style.TextAlign.Center)
        AnnouncedText(text, style = Type.body.copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center), color = Tagalong.colors.onSurfaceVariant)
        action?.invoke()
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit, danger: Boolean = false, dismiss: String = stringResource(R.string.cancel), extra: (@Composable () -> Unit)? = null) {
    AlertDialog(
        onDismiss, { TextButton(onConfirm) { Text(confirm, style = Type.label, color = if (danger) Tagalong.colors.error else Tagalong.colors.primary) } },
        dismissButton = if (dismiss.isEmpty()) null else ({ TextButton(onDismiss) { Text(dismiss, style = Type.label) } }),
        title = { Text(title, style = Type.section) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { if (text.isNotEmpty()) Text(text, style = Type.body); extra?.invoke() } },
        containerColor = Tagalong.colors.surface, shape = RoundedCornerShape(32.dp),
    )
}

data class MenuEntry(val label: String, val icon: Int? = null, val danger: Boolean = false, val onClick: () -> Unit)

/** The three dots at the top of a screen. */
@Composable
fun MoreMenu(entries: List<MenuEntry>, tone: Tone = Tones.quiet) {
    var open by remember { mutableStateOf(false) }
    Box {
        RoundButton(R.drawable.ic_more_vert, stringResource(R.string.more), { open = true }, tone = tone)
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(20.dp), containerColor = Tagalong.extra.row) {
            entries.forEach { e ->
                val color = if (e.danger) Tagalong.colors.error else Tagalong.colors.onSurface
                DropdownMenuItem({ Text(e.label, style = Type.label, color = color) }, { open = false; e.onClick() }, leadingIcon = e.icon?.let { { Symbol(it, Modifier.size(22.dp), tint = color) } })
            }
        }
    }
}

/** A rounded card with free content. */
@Composable
fun Card(modifier: Modifier = Modifier, tone: Tone = Tones.row, shape: Shape = RoundedCornerShape(28.dp), onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    CompositionLocalProvider(LocalContentColor provides tone.content) {
        Column(modifier.clip(shape).background(tone.container).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier), content = content)
    }
}
