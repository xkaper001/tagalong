@file:OptIn(ExperimentalTextApi::class)
package dev.xkaper.tagalong.core.designsystem

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** One cut of Google Sans Flex, always with fully rounded ends. */
private fun flex(weight: Int, width: Float, opticalSize: Float) = FontFamily(
    Font(
        R.font.google_sans_flex, FontWeight(weight),
        variationSettings = FontVariation.Settings(
            FontVariation.weight(weight), FontVariation.width(width),
            FontVariation.Setting("ROND", 100f), FontVariation.Setting("opsz", opticalSize),
        ),
    ),
)

private val displayFamily = flex(900, 128f, 72f)
private val titleFamily = flex(850, 115f, 24f)
private val strongFamily = flex(700, 100f, 16f)
private val bodyFamily = flex(550, 100f, 16f)
private val codeFamily = FontFamily(Font(R.font.google_sans_code, FontWeight(600), variationSettings = FontVariation.Settings(FontVariation.weight(600))))

private fun style(family: FontFamily, weight: Int, size: TextUnit, line: TextUnit, tracking: TextUnit = 0.sp) = TextStyle(
    fontFamily = family, fontWeight = FontWeight(weight), fontSize = size, lineHeight = line, letterSpacing = tracking,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

/** Names used by the screens. The sizes come from the design brief. */
object Type {
    fun headline(size: TextUnit) = style(displayFamily, 900, size, size * 0.98f, (-0.025).em)
    val cardTitle = style(displayFamily, 900, 22.sp, 25.sp, (-0.01).em)
    val section = style(titleFamily, 850, 22.sp, 28.sp)
    val item = style(strongFamily, 700, 16.sp, 21.sp)
    val button = style(strongFamily, 700, 18.sp, 23.sp)
    val label = style(strongFamily, 700, 15.sp, 20.sp)
    val body = style(bodyFamily, 550, 16.sp, 23.sp)
    val small = style(bodyFamily, 550, 13.5.sp, 19.sp)
    val lead = style(flex(600, 100f, 18f), 600, 17.5.sp, 25.sp)
    val code = style(codeFamily, 600, 16.sp, 23.sp)
    val bar = style(strongFamily, 700, 12.5.sp, 16.sp)
}

internal val tagalongTypography = Typography(
    displayLarge = Type.headline(60.sp), displayMedium = Type.headline(52.sp), displaySmall = Type.headline(46.sp),
    headlineLarge = Type.headline(40.sp), headlineMedium = Type.headline(32.sp), headlineSmall = Type.section,
    titleLarge = Type.section, titleMedium = Type.item, titleSmall = Type.label,
    bodyLarge = Type.body, bodyMedium = Type.body.copy(fontSize = 14.5.sp, lineHeight = 21.sp), bodySmall = Type.small,
    labelLarge = Type.label, labelMedium = Type.bar, labelSmall = Type.bar,
)
