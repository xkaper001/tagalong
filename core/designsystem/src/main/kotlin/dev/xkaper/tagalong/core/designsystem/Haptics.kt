package dev.xkaper.tagalong.core.designsystem

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.staticCompositionLocalOf

/** Everything the app lets you feel. The Buzz switch in Settings turns all of it off. */
class Haptics(private val vibrator: Vibrator?) {
    var on = true

    /** A light tick: another tab, option, switch or place in a list. */
    fun tick() = touch(if (Build.VERSION.SDK_INT >= 29) VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK) else VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE))

    /** Stronger than a tick: a hold is complete, or a tag sits steady. */
    fun strike() = touch(if (Build.VERSION.SDK_INT >= 29) VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK) else VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE))

    /** One long pulse: it worked. [sample] plays it even while the setting is still being switched on. */
    fun success(sample: Boolean = false) = result(VibrationEffect.createOneShot(LONG, VibrationEffect.DEFAULT_AMPLITUDE), sample)

    /** Two short pulses: it did not work. */
    fun failure() = result(VibrationEffect.createWaveform(longArrayOf(0, SHORT, 110, SHORT), -1))

    /** Grows for [millis] while a finger stays down. Where strength is fixed, taps come closer together instead. */
    fun build(millis: Int) {
        val steps = 16
        val step = millis.toLong() / steps
        touch(
            if (vibrator?.hasAmplitudeControl() == true) VibrationEffect.createWaveform(LongArray(steps) { step }, IntArray(steps) { 12 + 128 * it / (steps - 1) }, -1)
            else VibrationEffect.createWaveform(taps(millis), -1),
        )
    }

    fun stop() { vibrator?.cancel() }

    /** Follows the phone's own setting for touch feedback. */
    private fun touch(effect: VibrationEffect) { if (on) play(effect, false) }
    /** Counts as feedback from the phone's hardware, so it is apart from touch feedback on Android 13 and newer. */
    private fun result(effect: VibrationEffect, sample: Boolean = false) { if (on || sample) play(effect, true) }

    private fun play(effect: VibrationEffect, result: Boolean) {
        val v = vibrator?.takeIf { it.hasVibrator() } ?: return
        // A phone maker's vibration service must never break a finished write.
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) v.vibrate(effect, VibrationAttributes.createForUsage(if (result) VibrationAttributes.USAGE_HARDWARE_FEEDBACK else VibrationAttributes.USAGE_TOUCH))
            else @Suppress("DEPRECATION") v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        }
    }

    companion object {
        const val LONG = 320L
        const val SHORT = 70L

        fun of(context: Context) = Haptics(if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator else context.getSystemService(Vibrator::class.java))

        /** Pauses and taps, alternating, starting with a pause. */
        internal fun taps(millis: Int): LongArray {
            val out = ArrayList<Long>()
            var used = 0L
            var pause = 220L
            while (used + pause + TAP <= millis) { out += pause; out += TAP; used += pause + TAP; pause = (pause * 0.82f).toLong().coerceAtLeast(45) }
            return out.toLongArray()
        }
        private const val TAP = 14L
    }
}

/** Silent unless the app provides the phone's own, so previews and drawings need nothing. */
val LocalHaptics = staticCompositionLocalOf { Haptics(null) }
