package dev.xkaper.tagalong.core.system

import android.app.Application
import android.app.NotificationManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Handler
import android.view.KeyEvent
import dev.xkaper.tagalong.core.tasks.ActionRegistry
import dev.xkaper.tagalong.core.tasks.Step
import dev.xkaper.tagalong.core.tasks.StepOutcome
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowCameraCharacteristics
import org.robolectric.shadows.ShadowCameraManager

/** Like a phone, this one reports the light as soon as somebody listens. */
@Implements(CameraManager::class)
class TorchCameraManager : ShadowCameraManager() {
    @Implementation override fun registerTorchCallback(callback: CameraManager.TorchCallback, handler: Handler?) {
        super.registerTorchCallback(callback, handler)
        callback.onTorchModeChanged("0", getTorchMode("0"))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], shadows = [TorchCameraManager::class])
class ToggleTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val launcher = Launcher(app)
    private val executor = AndroidStepExecutor(app, SystemControl(emptyList(), { null }, { false }), Permissions(app), launcher) { _, _, _ -> false }
    private suspend fun run(action: String, on: String) = assertEquals(StepOutcome.Done, executor.run(Step.Action(action, mapOf("on" to on))))

    @Test fun `the flashlight toggles, also when it was switched outside the app`() = runTest {
        val cameras = app.getSystemService(CameraManager::class.java)
        val light = shadowOf(cameras)
        val back = ShadowCameraCharacteristics.newCameraCharacteristics().also { shadowOf(it).set(CameraCharacteristics.FLASH_INFO_AVAILABLE, true) }
        light.addCamera("0", back); cameras.setTorchMode("0", false)
        for (now in listOf(true, false)) { run("flashlight", ActionRegistry.TOGGLE); assertEquals(now, light.getTorchMode("0")) }
        cameras.setTorchMode("0", true); run("flashlight", ActionRegistry.TOGGLE); assertEquals(false, light.getTorchMode("0"))
        run("flashlight", ActionRegistry.ON); run("flashlight", ActionRegistry.ON); assertEquals(true, light.getTorchMode("0"))
    }

    @Test fun `do not disturb toggles`() = runTest {
        val n = app.getSystemService(NotificationManager::class.java); shadowOf(n).setNotificationPolicyAccessGranted(true); n.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        run("dnd", ActionRegistry.TOGGLE); assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, n.currentInterruptionFilter)
        run("dnd", ActionRegistry.TOGGLE); assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, n.currentInterruptionFilter)
    }

    @Test fun `the ringer goes to the chosen quiet mode and back to ring`() = runTest {
        shadowOf(app.getSystemService(NotificationManager::class.java)).setNotificationPolicyAccessGranted(true)
        val audio = app.getSystemService(AudioManager::class.java)
        suspend fun switch(mode: String) = assertEquals(StepOutcome.Done, executor.run(Step.Action("ringer_switch", mapOf("mode" to mode))))
        for ((mode, quiet) in listOf("ring_vibrate" to AudioManager.RINGER_MODE_VIBRATE, "ring_silent" to AudioManager.RINGER_MODE_SILENT)) {
            audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
            switch(mode); assertEquals(quiet, audio.ringerMode)
            switch(mode); assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
        }
        // Any quiet mode goes back to ring, also the one that was not chosen.
        audio.ringerMode = AudioManager.RINGER_MODE_SILENT; switch("ring_vibrate"); assertEquals(AudioManager.RINGER_MODE_NORMAL, audio.ringerMode)
    }

    @Test fun `play or pause sends the one key for both`() = runTest {
        // Nothing plays here, so nothing can confirm it.
        assertEquals(StepOutcome.Unconfirmed, executor.run(Step.Action("media_play_pause")))
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE), shadowOf(app.getSystemService(AudioManager::class.java)).dispatchedMediaKeyEvents.map { it.keyCode })
    }
}
