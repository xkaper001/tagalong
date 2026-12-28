package dev.xkaper.tagalong.app

import android.view.WindowManager
import android.graphics.drawable.ColorDrawable
import android.graphics.Color
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import dev.xkaper.tagalong.core.data.Library
import dev.xkaper.tagalong.core.ndef.*
import dev.xkaper.tagalong.core.tasks.*
import dev.xkaper.tagalong.feature.tasks.LiveRun
import dev.xkaper.tagalong.feature.tasks.TaskNotices
import dev.xkaper.tagalong.feature.tasks.TaskRuns
import dev.xkaper.tagalong.feature.tasks.TaskService
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** A tag with a task that is touched while another app is on screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TapTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val quiet = TaskDef("mine", "Quiet", listOf(Step.Action("dnd", mapOf("on" to ActionRegistry.TOGGLE))))

    @Before fun allow() {
        AppFlowTest.keystore()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(manager).setNotificationsEnabled(true)
        shadowOf(manager).setNotificationPolicyAccessGranted(true); manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
    }

    private fun intent(task: TaskDef, uid: Int = 1) = Intent(NfcAdapter.ACTION_NDEF_DISCOVERED).setClass(app, TapActivity::class.java)
        .putExtra(NfcAdapter.EXTRA_NDEF_MESSAGES, arrayOf(NdefMessage(NdefCodec.encode(listOf(RecordCodec.encode(Draft.of(RecordType.Task, FieldId.TaskJson to TaskJson.encode(task))))))))
        .putExtra(NfcAdapter.EXTRA_TAG, Tag::class.java.methods.first { it.name == "createMockTag" }.let { m -> m.invoke(null, *arrayOf<Any>(byteArrayOf(4, uid.toByte()), IntArray(0), emptyArray<Bundle>(), 0L).take(m.parameterCount).toTypedArray()) } as Tag)

    private fun touch(task: TaskDef, own: Boolean = true, uid: Int = 1): TapActivity {
        // An activity without a tag, only to reach the library.
        if (own) runBlocking { Robolectric.buildActivity(TapActivity::class.java, Intent()).create().get().library.saveTask(task) }
        ShadowLooper.idleMainLooper(); opened()
        val c: ActivityController<TapActivity> = Robolectric.buildActivity(TapActivity::class.java, intent(task, uid)).setup()
        until { c.get().isFinishing }
        return c.get()
    }
    private fun until(ready: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!ready()) { check(System.nanoTime() < end) { "Nothing happened in time" }; ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS); Thread.sleep(5) }
    }
    /** Whether Android agrees cannot be seen here: Live Updates are switched off in the simulated one. */
    private fun asksForLive(n: Notification) = n.extras.getBoolean("android.requestPromotedOngoing") && n.flags and Notification.FLAG_ONGOING_EVENT != 0
    private fun opened() = generateSequence { shadowOf(app).nextStartedActivity }.toList()

    @Test fun `an own task runs without the app and its result shows as a Live Update`() {
        val a = touch(quiet)
        assertEquals("nothing opens", emptyList<Intent>(), opened())
        until { a.runs.current.value?.finished == true }
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, manager.currentInterruptionFilter)
        assertNull("a quick task needs no service", shadowOf(app).nextStartedService)
        assertTrue("leaves by itself", shadowOf(manager).getNotification(TaskNotices.ID).timeoutAfter > 0)
        val n = shadowOf(manager).getNotification(TaskNotices.ID)
        assertEquals("Quiet", n.extras.getString(Notification.EXTRA_TITLE)); assertEquals("Do not disturb: Done", n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertTrue("asks to be a Live Update", asksForLive(n))
    }

    @Test fun `a task that takes a while goes on in the service`() {
        val a = touch(quiet.copy(id = "slow", steps = listOf(Step.Wait(60)) + quiet.steps))
        assertEquals(TaskService::class.java.name, shadowOf(app).nextStartedService?.component?.className)
        assertTrue(a.runs.current.value?.running == true)
        val service = Robolectric.buildService(TaskService::class.java, Intent()).create().startCommand(0, 1)
        assertEquals("Waiting 60 seconds", shadowOf(manager).getNotification(TaskNotices.ID).extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        service.get().onStartCommand(Intent().setAction(TaskNotices.STOP), 0, 2)
        until { shadowOf(service.get()).isStoppedBySelf }
        assertEquals(false, a.runs.current.value?.running); assertNull(shadowOf(manager).getNotification(TaskNotices.ID))
    }

    /** Without this flag Android paints the status bar black, and that strip flashes when the activity closes. */
    @Test fun `the tap itself shows nothing`() {
        val window = touch(quiet.copy(id = "unseen")).window
        assertTrue(window.attributes.flags and WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS != 0)
        assertEquals(Color.TRANSPARENT, (window.decorView.background as? ColorDrawable)?.color ?: Color.TRANSPARENT)
        assertEquals(0, window.attributes.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND)
    }

    @Test fun `a tag that stays on the phone runs once, and another touch runs again`() {
        val a = touch(quiet); val first = a.runs.current.value?.id
        assertEquals(first, touch(quiet).runs.current.value?.id)
        assertNotEquals(first, touch(quiet, uid = 2).runs.current.value?.id)
    }

    @Test fun `tasks to look at first open the app and do not run`() {
        val wait = quiet.copy(id = "long", steps = quiet.steps + Step.Wait(121))
        for ((task, own) in listOf(quiet.copy(id = "stranger") to false, quiet.copy(id = "asks", askFirst = true) to true, wait to true)) {
            val a = touch(task, own)
            assertEquals(task.id, listOf(MainActivity::class.java.name), opened().map { it.component?.className })
            assertNull(task.id, a.runs.current.value)
        }
    }

    @Test @Config(sdk = [32]) fun `with notifications switched off the app opens as before`() {
        shadowOf(manager).setNotificationsEnabled(false)
        val a = touch(quiet)
        assertEquals(listOf(MainActivity::class.java.name), opened().map { it.component?.className }); assertNull(a.runs.current.value)
    }

    /** The tag has often left by the time the user has answered Android's question. */
    @Test fun `without notifications the app runs the task without the tag, and only once`() {
        shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS); shadowOf(manager).setNotificationsEnabled(false)
        runBlocking { Robolectric.buildActivity(TapActivity::class.java, Intent()).create().get().library.saveTask(quiet) }
        ShadowLooper.idleMainLooper(); opened()
        val tap = Robolectric.buildActivity(TapActivity::class.java, intent(quiet, uid = 3)).setup().get()
        shadowOf(tap).lastRequestedPermission?.let { tap.onRequestPermissionsResult(it.requestCode, it.requestedPermissions, intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED)) }
        until { tap.isFinishing }
        val open = opened().single { it.component?.className == MainActivity::class.java.name }
        assertNull("the app does not look for the tag", open.getParcelableExtra<Tag>(NfcAdapter.EXTRA_TAG))
        assertNull(tap.runs.current.value)
        val c = Robolectric.buildActivity(MainActivity::class.java, open).setup()
        until { tap.runs.current.value?.finished == true }
        assertEquals(NotificationManager.INTERRUPTION_FILTER_PRIORITY, manager.currentInterruptionFilter)
        assertFalse("the same intent again only shows it", tap.runs.takeForApp(TaskJson.encode(quiet)))
        c.pause().stop().destroy()
    }

    @Test fun `what the notification says`() {
        val notices = TaskNotices(app)
        fun text(n: Notification) = n.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        val step = quiet.steps[0] as Step.Action
        val two = LiveRun(1, quiet, 2, listOf(step to StepOutcome.Done, Step.Action("open_app") to null))
        val n = notices.working(two, blocked = true)
        assertEquals("Tap to go on: Open an app", text(n)); assertTrue(asksForLive(n)); assertEquals("Stop", n.actions.single().title)
        assertEquals("Open an app", text(notices.working(two, false)))
        assertEquals("Waiting 30 seconds", text(notices.working(two.copy(waiting = 30, waitingUntil = 5), false)))
        val bad = notices.result(two.copy(running = false, finished = true, log = listOf(step to StepOutcome.NeedsPermission(Need.DoNotDisturbAccess))))
        assertEquals("1 step needs a look", text(bad)); assertEquals("stays until seen", 0, bad.timeoutAfter); assertEquals(0, bad.flags and Notification.FLAG_ONGOING_EVENT)
    }

    @Test fun `the notification only shows the task in the app`() {
        val shown = shadowOf(TaskNotices(app).working(LiveRun(1, quiet, 1), false).contentIntent).savedIntent
        val c = Robolectric.buildActivity(MainActivity::class.java, shown).setup()
        repeat(20) { ShadowLooper.runUiThreadTasksIncludingDelayedTasks(); Thread.sleep(20) }
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALL, manager.currentInterruptionFilter)
        c.pause().stop().destroy()
    }
}
