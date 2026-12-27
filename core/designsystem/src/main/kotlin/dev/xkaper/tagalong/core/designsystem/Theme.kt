package dev.xkaper.tagalong.core.designsystem

import android.provider.Settings
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

/** True when the user switched animations off in Android. Screens then show finished states and nothing loops. */
val LocalReduceMotion = staticCompositionLocalOf { false }

@Composable
fun TagalongTheme(palette: Palette = Palette.Fern, dark: Boolean = false, content: @Composable () -> Unit) {
    val colors = remember(palette, dark) { colorsFor(palette, dark) }
    val extras = remember(palette, dark) { extrasFor(palette, colors, dark) }
    val resolver = LocalContext.current.contentResolver
    val still = remember { runCatching { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false) }
    CompositionLocalProvider(LocalExtraColors provides extras, LocalReduceMotion provides (LocalReduceMotion.current || still)) {
        MaterialExpressiveTheme(colorScheme = colors, motionScheme = MotionScheme.expressive(), typography = tagalongTypography, content = content)
    }
}

object Tagalong {
    val colors @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme
    val extra @Composable @ReadOnlyComposable get() = LocalExtraColors.current
    val motion @Composable @ReadOnlyComposable get() = MaterialTheme.motionScheme
}
