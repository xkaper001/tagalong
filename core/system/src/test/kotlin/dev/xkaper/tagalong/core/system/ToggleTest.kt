package dev.xkaper.tagalong.core.system

import android.app.Application
import android.app.NotificationManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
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
}
