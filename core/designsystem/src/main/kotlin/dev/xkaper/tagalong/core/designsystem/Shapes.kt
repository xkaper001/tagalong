@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.xkaper.tagalong.core.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Cubic
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.star

/** Shapes carry meaning, so screens ask for a meaning and never for a polygon. */
enum class Form {
    /** Everyday tools. */ Everyday,
    /** Inspecting. */ Inspect,
    /** Protecting. */ Protect,
    /** Expert tools. */ Expert,
    /** Featured items. */ Featured,
    /** Success and alerts. */ Moment,
    /** Waiting for a tag. */ Waiting,
    /** The Scan button. */ Rounded;

    val polygon: RoundedPolygon get() = when (this) {
        Everyday -> cookie8
        Inspect -> MaterialShapes.Cookie6Sided
        Protect -> MaterialShapes.Cookie4Sided
        Expert -> MaterialShapes.Clover4Leaf
        Featured -> MaterialShapes.Flower
        Moment -> MaterialShapes.SoftBurst
        Waiting -> MaterialShapes.Cookie12Sided
        Rounded -> roundedSquare
    }
}

/** Material has cookies with 4, 6, 7, 9 and 12 sides. This is the missing one with 8. */
private val cookie8: RoundedPolygon by lazy {
    RoundedPolygon.star(8, innerRadius = 0.77f, rounding = CornerRounding(0.24f, 0.35f), innerRounding = CornerRounding(0.24f, 0.35f)).normalized()
}
private val roundedSquare: RoundedPolygon by lazy {
    RoundedPolygon(4, 1.4142135f, rounding = CornerRounding(0.7f, 0.35f)).transformed { x, y ->
        val c = 0.70710677f
        androidx.collection.FloatFloatPair(x * c - y * c, x * c + y * c)
    }.normalized()
}

/** Turns unit curves into a path of the wanted size. */
internal fun List<Cubic>.toPath(size: Size): Path {
    val path = Path()
    forEachIndexed { i, c ->
        if (i == 0) path.moveTo(c.anchor0X, c.anchor0Y)
        path.cubicTo(c.control0X, c.control0Y, c.control1X, c.control1Y, c.anchor1X, c.anchor1Y)
    }
    path.close()
    path.transform(Matrix().apply { scale(size.width, size.height) })
    return path
}

private class PolygonShape(private val form: Form) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Generic(form.polygon.cubics.toPath(size))
    override fun equals(other: Any?) = other is PolygonShape && other.form == form
    override fun hashCode() = form.hashCode()
}

fun Form.shape(): Shape = PolygonShape(this)

/** One filled shape with something inside. Decoration only, so it says nothing to TalkBack by itself. */
@Composable
fun FormBox(form: Form, color: Color, modifier: Modifier = Modifier, rotation: Float = 0f, content: @Composable BoxScope.() -> Unit = {}) {
    Box(modifier.drawBehind {
        rotate(rotation) { drawPath(form.polygon.cubics.toPath(size), color) }
    }, contentAlignment = Alignment.Center, content = content)
}

internal fun DrawScope.drawMorph(morph: Morph, progress: Float, color: Color, center: Offset, diameter: Float, rotation: Float = 0f) {
    val path = morph.asCubics(progress).toPath(Size(diameter, diameter))
    translate(center.x - diameter / 2, center.y - diameter / 2) {
        rotate(rotation, Offset(diameter / 2, diameter / 2)) { drawPath(path, color) }
    }
}

/**
 * A shape that keeps changing between [forms]. Only the two hero moments use it, Scan and Written.
 * It stands still when animations are off.
 */
@Composable
fun MorphingBox(forms: List<Form>, color: Color, modifier: Modifier = Modifier, running: Boolean = true, content: @Composable BoxScope.() -> Unit = {}) {
    val still = LocalReduceMotion.current || !running || forms.size < 2
    if (still) return FormBox(forms.first(), color, modifier, content = content)
    val morphs = remember(forms) { forms.indices.map { Morph(forms[it].polygon, forms[(it + 1) % forms.size].polygon) } }
    var index by remember(forms) { mutableIntStateOf(0) }
    val progress = remember(forms) { Animatable(0f) }
    val spring = Tagalong.motion.slowSpatialSpec<Float>()
    LaunchedEffect(forms) {
        while (true) {
            kotlinx.coroutines.delay(650)
            progress.animateTo(1f, spring)
            index = (index + 1) % forms.size
            progress.snapTo(0f)
        }
    }
    val turn by rememberInfiniteTransition(label = "turn").animateFloat(0f, 360f, infiniteRepeatable(tween(40_000, easing = LinearEasing), RepeatMode.Restart), label = "turn")
    Box(modifier.drawBehind { drawMorph(morphs[index], progress.value.coerceIn(0f, 1.1f), color, center, size.minDimension, turn) }, contentAlignment = Alignment.Center, content = content)
}
