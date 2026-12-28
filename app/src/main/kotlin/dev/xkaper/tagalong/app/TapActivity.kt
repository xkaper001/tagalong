package dev.xkaper.tagalong.app

import android.Manifest
import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import dev.xkaper.tagalong.core.analytics.Analytics
import dev.xkaper.tagalong.core.data.Library
import dev.xkaper.tagalong.core.data.ScanDesk
import dev.xkaper.tagalong.core.data.SettingsStore
import dev.xkaper.tagalong.core.ndef.*
import dev.xkaper.tagalong.core.nfc.AndroidTagSession
import dev.xkaper.tagalong.core.nfc.JobKind
import dev.xkaper.tagalong.core.nfc.TagWorkbench
import dev.xkaper.tagalong.core.system.Launcher
import dev.xkaper.tagalong.core.system.SystemControl
import dev.xkaper.tagalong.core.tasks.*
import dev.xkaper.tagalong.feature.tasks.TaskNotices
import dev.xkaper.tagalong.feature.tasks.TaskRuns
import dev.xkaper.tagalong.feature.tasks.TaskService
import dev.xkaper.tagalong.feature.tasks.isAutomatic
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Android hands a tag only to an activity, so this one takes tags with a task. It shows nothing: the task goes to
 * [TaskService] and whatever was on screen stays there. The app itself opens only when the user has to look first.
 */
@AndroidEntryPoint
class TapActivity : ComponentActivity() {
    @Inject lateinit var bench: TagWorkbench
    @Inject lateinit var desk: ScanDesk
    @Inject lateinit var library: Library
    @Inject lateinit var runs: TaskRuns
    @Inject lateinit var control: SystemControl
    @Inject lateinit var launcher: Launcher
    @Inject lateinit var analytics: Analytics
    @Inject lateinit var settings: SettingsStore

    private var answer: CompletableDeferred<Unit>? = null
    private val ask = registerForActivityResult(ActivityResultContracts.RequestPermission()) { answer?.complete(Unit) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Otherwise Android may tint the navigation bar to keep its buttons readable.
        if (Build.VERSION.SDK_INT >= 29) { window.isNavigationBarContrastEnforced = false; window.isStatusBarContrastEnforced = false }
        // Android brought this back after it was gone. That tag has left long ago.
        if (savedInstanceState != null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return finish()
        lifecycleScope.launch { if (!take(intent)) startActivity(Intent(intent).setClass(this@TapActivity, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish() }
    }

    /** False when this one belongs on the screen: made by someone else, asks first, waits long, or could not show itself. */
    private suspend fun take(intent: Intent): Boolean {
        val tag = IntentCompat.getParcelableExtra(intent, NfcAdapter.EXTRA_TAG, Tag::class.java) ?: return false
        val task = taskIn(intent) ?: return false
        if (task.askFirst || task.steps.longestWait() > TaskService.MAX_WAIT || !library.isOwnTask(task)) return false
        val notices = TaskNotices(this)
        // Once Android stops asking, this comes back at once.
        if (!notices.allowed && Build.VERSION.SDK_INT >= 33) { answer = CompletableDeferred(); ask.launch(Manifest.permission.POST_NOTIFICATIONS); answer?.await() }
        val session = AndroidTagSession(tag)
        if (!bench.claim(session)) { session.close(); return true }
        (application as TagalongApp).background.launch { desk.noteTap(session) }
        analytics.tagJob(JobKind.Read.name, "done")
        if (!notices.allowed) {
            // The task is already read. The tag may have left while Android asked, so the app must not look for it again.
            runs.leaveForApp(task)
            startActivity(Intent(this, MainActivity::class.java).setAction(TaskNotices.SHOW).putExtra(TaskNotices.EXTRA_TASK, TaskJson.encode(task)).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        }
        val opens = task.steps.allActions().any { a -> ActionRegistry[a.action]?.let { s -> !s.isAutomatic(s.switch?.let { mapOf(it to control.routeFor(it)) }.orEmpty()) } == true }
        notices.makeRoom()
        val id = runs.start(task)
        // Most tasks are done at once. They need no service, and a single notification does not flicker.
        val quick = withTimeoutOrNull(QUICK_MILLIS) { runs.current.first { it?.id != id || !it.running } }
        if (quick != null) { if (quick.id == id) notices.finish(quick, settings); return true }
        runCatching { TaskService.start(this) }
        // Android lets an app open another one only while it is in front. So stay until the first page is open.
        if (opens) withTimeoutOrNull(OPEN_MILLIS) { runs.current.first { it?.id != id || !it.running || it.waiting != null || it.log.any { (_, o) -> o == StepOutcome.OpenedPage } } }
        return true
    }

    override fun onResume() { super.onResume(); launcher.foreground.value = true }
    override fun onPause() { launcher.foreground.value = false; super.onPause() }

    companion object {
        private const val OPEN_MILLIS = 5_000L
        private const val QUICK_MILLIS = 300L

        /** Read from the intent, which already holds the content, so the tag may leave at once. */
        internal fun taskIn(intent: Intent): TaskDef? = runCatching {
            val message = IntentCompat.getParcelableArrayExtra(intent, NfcAdapter.EXTRA_NDEF_MESSAGES, NdefMessage::class.java)?.firstOrNull() as? NdefMessage ?: return null
            NdefCodec.parse(message.toByteArray()).firstNotNullOfOrNull { r -> RecordCodec.decode(r)?.takeIf { it.type == RecordType.Task } }?.let { TaskJson.decode(it[FieldId.TaskJson]) }
        }.getOrNull()
    }
}
