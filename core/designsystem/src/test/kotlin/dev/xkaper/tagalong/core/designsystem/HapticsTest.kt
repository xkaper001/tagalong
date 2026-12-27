package dev.xkaper.tagalong.core.designsystem

import android.content.Context
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HapticsTest {
    /** Like a phone with animations switched off. */
    private object NoAnimations : MotionDurationScale { override val scaleFactor = 0f }

    @get:Rule val rule = createComposeRule(NoAnimations)
    private val context: Context = RuntimeEnvironment.getApplication()
    private val phone = shadowOf(context.getSystemService(VibratorManager::class.java).defaultVibrator)
    private val haptics = Haptics.of(context)

    /** The simulated phone keeps the played effect in a field without a getter. */
    private fun lastEffect(): Int {
        val played = org.robolectric.shadows.ShadowVibrator::class.java.getDeclaredField("vibrationEffectSegments").apply { isAccessible = true }.get(null) as List<*>
        val last = played.last()!!
        return last.javaClass.getMethod("getEffectId").invoke(last) as Int
    }

    @Test fun `success is long and failure is two short pulses`() {
        haptics.success(); assertEquals(320L, phone.milliseconds)
        haptics.failure(); assertArrayEquals(longArrayOf(0, 70, 110, 70), phone.pattern)
    }

    @Test fun `nothing buzzes when switched off`() {
        haptics.on = false
        haptics.success(); haptics.failure(); haptics.tick(); haptics.strike(); haptics.build(1600)
        assertFalse(phone.isVibrating)
        haptics.success(sample = true); assertEquals(320L, phone.milliseconds)
    }

    @Test fun `taps come closer together and end in time`() {
        val t = Haptics.taps(1600)
        assertTrue(t.sum() <= 1600); assertTrue(t.size > 12)
        val pauses = t.filterIndexed { i, _ -> i % 2 == 0 }
        assertEquals(pauses.sortedDescending(), pauses)
    }

    @Test fun `options and switches tick`() {
        rule.setContent { CompositionLocalProvider(LocalHaptics provides haptics) { TagalongTheme { ConnectedButtons(listOf("One", "Two"), 0, {}) } } }
        rule.onNodeWithText("One").performClick(); assertFalse("already chosen", phone.isVibrating)
        rule.onNodeWithText("Two").performClick(); assertEquals(VibrationEffect.EFFECT_TICK, lastEffect())
    }

    @Test fun `a hold needs its full time even without animations`() {
        var done = 0
        rule.mainClock.autoAdvance = false
        rule.setContent { CompositionLocalProvider(LocalHaptics provides haptics) { TagalongTheme { HoldButton("Hold", "Sure?", "Text", "Yes", { done++ }) } } }
        rule.mainClock.advanceTimeByFrame()
        val button = rule.onNodeWithText("Hold")
        button.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(1000)
        assertTrue(phone.isVibrating); assertEquals(0, done)
        button.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(1000)
        assertTrue("stops when let go", phone.isCancelled); assertEquals(0, done)
        rule.onNodeWithText("Keep", substring = true).performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(1800)
        assertEquals(1, done); assertEquals(VibrationEffect.EFFECT_HEAVY_CLICK, lastEffect())
    }
}
