package dev.xkaper.tagalong.core.designsystem

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h1150dp-mdpi")
class DesignTest {
    @get:Rule val rule = createComposeRule()

    private fun shot(name: String) {
        val file = File(System.getProperty("shots"), "$name.png").also { it.parentFile.mkdirs() }
        file.outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun foundations() {
        rule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                Row {
                    for (dark in listOf(false, true)) TagalongTheme(dark = dark) {
                        Screen(Modifier.width(640.dp)) {
                            Headline("Color, shape, type")
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Form.entries.forEach { FormBox(it, Tagalong.colors.primary, Modifier.size(64.dp)) } }
                            Headline("Tap a tag", size = 72.sp); Headline("Build your tag", size = 46.sp)
                            SectionTitle("When a tag is read")
                            ConnectedButtons(listOf("Read", "Save", "Many"), 0, {})
                            ButtonRow { BigButton("Write", {}, icon = R.drawable.ic_contactless); BigButton("Copy", {}, tone = Tones.mint, corner = 24.dp); SideButton(R.drawable.ic_add, "Add", {}) }
                            Segments(listOf("Buzz", "Play a sound", "Row")) { t, s ->
                                if (t == "Row") ItemRow(t, s, subtitle = "Something", onClick = {}, leading = { Badge(Form.Inspect, R.drawable.ic_memory, Tones.yellow) }, trailing = { Chevron() })
                                else SwitchRow(t, t == "Buzz", {}, s, subtitle = "A long pulse means it worked", icon = R.drawable.ic_vibration)
                            }
                            Field("Password", "secret", {}, secret = true)
                            Field("Address", "", {}, problem = "This needs an address", placeholder = "https://")
                            WavyBar(0.4f)
                            HoldButton("Hold to lock", "", "", "", {}, icon = R.drawable.ic_lock)
                            Note("The serial number and lock settings stay.", title = "Data pages only")
                            MainTab.entries.forEach { ShapeShifterBar(it, {}, Modifier.padding(top = 20.dp)) }
                        }
                    }
                }
            }
        }
        shot("foundations")
    }

    private fun contrast(a: Color, b: Color): Double { val x = a.luminance() + 0.05; val y = b.luminance() + 0.05; return (maxOf(x, y) / minOf(x, y)).toDouble() }

    @Test fun `every text pair has enough contrast in every scheme`() {
        val bad = ArrayList<String>()
        for (p in Palette.entries) for (dark in listOf(false, true)) {
            val c = colorsFor(p, dark); val x = extrasFor(p, c, dark)
            val pairs = mapOf(
                "surface" to (c.onSurface to c.surface), "quiet/surface" to (c.onSurfaceVariant to c.surface), "quiet/container" to (c.onSurfaceVariant to c.surfaceContainer),
                "quiet/high" to (c.onSurfaceVariant to c.surfaceContainerHigh), "quiet/row" to (c.onSurfaceVariant to x.row), "row" to (c.onSurface to x.row),
                "headline" to (c.primary to c.surface), "primary" to (c.onPrimary to c.primary), "mint" to (c.onPrimaryContainer to c.primaryContainer),
                "yellow" to (c.onSecondaryContainer to c.secondaryContainer), "pink" to (c.onTertiaryContainer to c.tertiaryContainer),
                "error" to (c.onError to c.error), "errorSoft" to (c.onErrorContainer to c.errorContainer), "error/surface" to (c.error to c.surface),
                "bar" to (x.onBar to x.bar), "barQuiet" to (x.onBarQuiet to x.bar), "code" to (x.onCode to x.codeBackground), "mint/bar" to (x.codeBackground to x.barMint),
                "deep" to (x.onBarQuiet to x.deep), "deepButton" to (x.onBar to x.deepButton), "strongMint" to (x.codeBackground to x.primaryStrong),
            )
            pairs.forEach { (n, q) -> contrast(q.first, q.second).let { if (it < 4.5) bad += "$p dark=$dark $n ${"%.2f".format(it)}" } }
        }
        assertEquals("", bad.joinToString("\n"))
    }
}
