package dev.xkaper.tagalong.core.designsystem

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleResumeEffect

/** Space the bottom bar covers. Zero on screens without it and beside the side bar. */
val LocalBarSpace = staticCompositionLocalOf { 0.dp }

/** True when a screen is shown as the right half of a wide window. It then has no back button and no bottom bar. */
val LocalInPane = staticCompositionLocalOf { false }

/** The tag open beside its list on a wide window, so the list can mark it. */
val LocalOpenTag = compositionLocalOf<Route.Tag?> { null }

@Composable
fun TopRow(onBack: (() -> Unit)?, modifier: Modifier = Modifier, title: String? = null, tone: Tone = Tones.quiet, actions: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 52.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (onBack != null) RoundButton(R.drawable.ic_arrow_back, stringResource(R.string.back), onBack, tone = tone)
        if (title != null) Text(title, Modifier.weight(1f), style = Type.button, textAlign = TextAlign.Center) else Spacer(Modifier.weight(1f))
        actions()
        if (title != null && onBack != null) Spacer(Modifier.size(48.dp))
    }
}

/** The row on the five main screens: the app name on the left. */
@Composable
fun HomeRow(actions: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        FitText(stringResource(R.string.brand), Type.button.copy(fontSize = 20.sp), Modifier.weight(1f).padding(start = 4.dp), color = Tagalong.colors.onSurface)
        actions()
    }
}

/**
 * The frame every screen shares: safe areas, a scrolling column and pinned buttons.
 * Content is limited to a comfortable width on large windows.
 */
@Composable
fun Screen(
    modifier: Modifier = Modifier, background: Color = Tagalong.colors.surface, contentColor: Color = Tagalong.colors.onSurface, spacing: Dp = 10.dp, scroll: Boolean = true, scrollState: ScrollState = rememberScrollState(),
    top: @Composable () -> Unit = {}, bottom: (@Composable ColumnScope.() -> Unit)? = null, bottomBackground: Color? = null, floating: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) {
    val bar = LocalBarSpace.current
    if (!LocalInPane.current) StatusBarIcons(background)
    CompositionLocalProvider(LocalContentColor provides contentColor) {
        Box(modifier.fillMaxSize().background(background), Alignment.TopCenter) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)), horizontalAlignment = Alignment.CenterHorizontally) {
                val insets = WindowInsets.safeDrawing.union(WindowInsets.ime).only(WindowInsetsSides.Bottom)
                Column(
                    Modifier.weight(1f).fillMaxWidth().then(if (scroll) Modifier.verticalScroll(scrollState) else Modifier)
                        .then(if (bottom == null) Modifier.windowInsetsPadding(insets) else Modifier), horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(PaddingValues(16.dp, 8.dp, 16.dp, 16.dp + if (bottom == null) bar else 0.dp)), Arrangement.spacedBy(spacing)) {
                        top()
                        content()
                    }
                }
                if (bottom != null) Column(
                    Modifier.fillMaxWidth().then(if (bottomBackground != null) Modifier.background(bottomBackground, androidx.compose.foundation.shape.RoundedCornerShape(topStart = 40.dp, topEnd = 40.dp)) else Modifier)
                        .windowInsetsPadding(insets).padding(bottom = bar),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(16.dp, if (bottomBackground != null) 16.dp else 8.dp, 16.dp, 14.dp), Arrangement.spacedBy(8.dp), content = bottom) }
            }
            if (floating != null) Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(end = 16.dp, bottom = 16.dp + bar), Alignment.BottomEnd) { floating() }
        }
    }
}

/** Top row plus headline, the start of most tool screens. */
@Composable
fun ToolScreen(headline: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}, subtitle: String? = null, headlineSize: TextUnit = 54.sp, headlineMaxLines: Int = 2,
    corner: (@Composable () -> Unit)? = null, bottom: (@Composable ColumnScope.() -> Unit)? = null, bottomBackground: Color? = null, spacing: Dp = 10.dp, content: @Composable ColumnScope.() -> Unit) {
    Screen(modifier, spacing = spacing, top = { TopRow(if (LocalInPane.current) null else onBack, actions = actions) }, bottom = bottom, bottomBackground = bottomBackground) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Headline(headline, size = headlineSize, maxLines = headlineMaxLines)
                if (subtitle != null) Text(subtitle, Modifier.padding(top = 4.dp), style = Type.lead, color = Tagalong.colors.onSurfaceVariant)
            }
            corner?.invoke()
        }
        content()
    }
}

/** Dark clock and battery on light screens, light ones on dark screens. */
@Composable
private fun StatusBarIcons(background: Color) {
    val view = androidx.compose.ui.platform.LocalView.current
    val light = background.luminance() > 0.4f
    LifecycleResumeEffect(light) {
        generateSequence(view.context) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()?.window?.let { w ->
            WindowCompat.getInsetsController(w, view).apply { isAppearanceLightStatusBars = light; isAppearanceLightNavigationBars = light }
        }
        onPauseOrDispose { }
    }
}
