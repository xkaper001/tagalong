package dev.xkaper.tagalong.core.designsystem

import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * Text that shrinks until every word fits on a line and the lines fit in [maxLines].
 * Below [minScale] it wraps to more lines, so nothing is ever cut off.
 */
@Composable
fun FitText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = LocalContentColor.current, maxLines: Int = 1, minScale: Float = 0.45f, align: TextAlign? = null) {
    val measurer = rememberTextMeasurer(32)
    val density = LocalDensity.current
    val base = if (align != null) style.copy(textAlign = align) else style
    val policy = remember(text, base, maxLines, minScale, density, measurer) { FitPolicy(text, base, maxLines, minScale, measurer) }
    Layout(modifier.semantics { this.text = AnnotatedString(text) }.drawBehind { policy.drawn.value?.let { drawText(it, color) } }, policy)
}

/** Also answers how tall it wants to be, so it can stand in rows whose items share one height. */
private class FitPolicy(private val text: String, private val style: TextStyle, private val maxLines: Int, private val minScale: Float, private val measurer: TextMeasurer) : MeasurePolicy {
    val drawn = mutableStateOf<TextLayoutResult?>(null)
    private val words = text.split(' ', '\n')

    private fun fit(width: Int, minWidth: Int = 0): TextLayoutResult {
        var scale = 1f
        while (scale > minScale) {
            val s = scaled(scale)
            val lines = measurer.measure(text, s, constraints = Constraints(maxWidth = width)).lineCount
            if (lines <= maxLines && words.all { measurer.measure(it, s, maxLines = 1, softWrap = false).size.width <= width }) break
            scale -= 0.04f
        }
        return measurer.measure(text, scaled(scale), constraints = Constraints(minWidth = minWidth, maxWidth = width))
    }
    private fun scaled(scale: Float) = style.copy(fontSize = style.fontSize * scale, lineHeight = style.lineHeight * scale)

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val r = fit(constraints.maxWidth, constraints.minWidth)
        drawn.value = r
        return layout(constraints.constrainWidth(r.size.width), constraints.constrainHeight(r.size.height), mapOf(FirstBaseline to r.firstBaseline.roundToInt(), LastBaseline to r.lastBaseline.roundToInt())) { }
    }
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = fit(width).size.height
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = fit(width).size.height
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = measurer.measure(text, style).size.width
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = words.maxOf { measurer.measure(it, scaled(minScale), maxLines = 1, softWrap = false).size.width }
}

/** The big line at the top of a screen. */
@Composable
fun Headline(text: String, modifier: Modifier = Modifier, size: TextUnit = 56.sp, color: Color = Tagalong.colors.primary, maxLines: Int = 2) =
    FitText(text, Type.headline(size), modifier.semantics { heading() }, color, maxLines)

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, color: Color = Tagalong.colors.onSurface) =
    Text(text, modifier.semantics { heading() }, style = Type.section, color = color)

/** Text that TalkBack reads out as soon as it changes. */
@Composable
fun AnnouncedText(text: String, modifier: Modifier = Modifier, style: TextStyle = Type.lead, color: Color = LocalContentColor.current, urgent: Boolean = false) =
    Text(text, modifier.semantics { liveRegion = if (urgent) LiveRegionMode.Assertive else LiveRegionMode.Polite }, style = style, color = color)

/** An icon from the bundled Material Symbols. Pass a [label] only when no text next to it says the same. */
@Composable
fun Symbol(icon: Int, modifier: Modifier = Modifier, label: String? = null, tint: Color = LocalContentColor.current) =
    Icon(painterResource(icon), label, modifier, tint)

internal val tight = (-0.01).em
internal val Dp.half get() = this / 2f
internal val minTarget = 48.dp
