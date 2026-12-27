package dev.xkaper.tagalong.feature.tasks

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import dev.xkaper.tagalong.core.data.SettingsStore
import dev.xkaper.tagalong.core.designsystem.Haptics
import dev.xkaper.tagalong.core.designsystem.R as D
import dev.xkaper.tagalong.core.system.Launcher
import dev.xkaper.tagalong.core.system.LiveUpdates
import dev.xkaper.tagalong.core.tasks.*
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * How a task looks while the app is not on screen: a Live Update on Android 16 and newer, with a chip in the status bar,
 * and a normal notification everywhere else or when the user switched Live Updates off.
 */
class TaskNotices(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    init {
        // High, so that it drops down for a moment where there is no chip. Silent, because the tag already made a sound.
        manager.createNotificationChannel(NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_HIGH)
            .setName(context.getString(R.string.live_channel)).setDescription(context.getString(R.string.live_channel_text)).setSound(null, null).setVibrationEnabled(false).setShowBadge(false).build())
    }

    val allowed: Boolean get() = manager.areNotificationsEnabled() && manager.getNotificationChannelCompat(CHANNEL)?.importance != NotificationManagerCompat.IMPORTANCE_NONE

    @SuppressLint("MissingPermission") // Without the permission Android drops it, and nothing else depends on it.
    fun show(n: Notification) = manager.notify(ID, n)
    fun clear() = manager.cancel(ID)

    /** Before another run. A capsule stays and changes, because taking it away and back makes it blink. Elsewhere only a new notification drops down again. */
    fun makeRoom() { if (LiveUpdates.isOn(context) != true) clear() }

    /** The end of a run: what happened, and one buzz for it. */
    suspend fun finish(run: LiveRun, settings: SettingsStore) {
        show(result(run))
        val haptics = Haptics.of(context).apply { on = settings.now().buzz }
        if (run.finished && run.problems == 0) haptics.success() else haptics.failure()
    }

    /** While it runs. [blocked] means that the next step has to open something, which Android only allows after a tap. */
    fun working(run: LiveRun, blocked: Boolean): Notification {
        val done = run.log.count { it.second != null }
        val step = run.log.lastOrNull()?.first?.let { ActionRegistry[it.action] }?.let { context.getString(it.look.title) }
        return base(run).apply {
            setContentText(when {
                blocked && step != null -> context.getString(R.string.live_tap, step)
                run.waiting != null -> context.resources.getQuantityString(R.plurals.waiting, run.waiting, run.waiting)
                else -> step ?: context.getString(R.string.running)
            })
            if (run.waiting != null) setWhen(run.waitingUntil).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
            else setShortCriticalText(if (blocked) context.getString(R.string.live_chip_tap) else "${(done + 1).coerceAtMost(run.planned.toInt().coerceAtLeast(1))}/${run.planned.coerceAtLeast(1)}")
            progress(done, run)
            live()
            addAction(D.drawable.ic_stop, context.getString(R.string.tasks_stop), PendingIntent.getService(context, 1, Intent(context, TaskService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE))
        }.build()
    }

    /** Good news leaves by itself. Anything that needs the user stays until it is seen. */
    fun result(run: LiveRun): Notification {
        val problems = run.problems
        val one = run.log.singleOrNull()?.let { (a, o) -> ActionRegistry[a.action]?.let { it to o } }
        return base(run).setAutoCancel(true).apply {
            setContentText(when {
                run.timedOut -> context.getString(R.string.live_timed_out)
                problems > 0 -> context.resources.getQuantityString(R.plurals.live_problems, problems, problems)
                run.log.isEmpty() -> context.getString(R.string.nothing_matched)
                one != null -> context.getString(R.string.live_one_done, context.getString(one.first.look.title), context.getString(one.second.text))
                else -> context.resources.getQuantityString(R.plurals.live_done, run.log.size, run.log.size)
            })
            if (run.finished && problems == 0) { setShortCriticalText(context.getString(R.string.live_chip_done)); progress(run.log.size, run); live(); setTimeoutAfter(RESULT_MILLIS) }
        }.build()
    }

    private fun base(run: LiveRun) = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(run.task.look.icon).setColor(GREEN).setShowWhen(false).setOnlyAlertOnce(true).setSilent(false)
        .setContentTitle(run.task.name.ifBlank { context.getString(R.string.a_task) })
        .setCategory(NotificationCompat.CATEGORY_PROGRESS).setLocalOnly(true)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .setContentIntent(PendingIntent.getActivity(context, 0, openIntent(context, run.task), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))

    private fun NotificationCompat.Builder.live() { setRequestPromotedOngoing(true); setOngoing(true) }

    /** One piece of the bar for every step, or a plain bar when there are too many. */
    private fun NotificationCompat.Builder.progress(done: Int, run: LiveRun) {
        val all = run.planned.coerceAtLeast(1)
        if (Build.VERSION.SDK_INT < 36) { if (all > 1) setProgress(100, (done * 100L / all).toInt().coerceAtMost(100), false); return }
        val pieces = if (all <= MAX_PIECES) all.toInt() else 1
        setStyle(NotificationCompat.ProgressStyle()
            .setProgressSegments(List(pieces) { NotificationCompat.ProgressStyle.Segment(100).setColor(GREEN) })
            .setProgress((done * 100L * pieces / all).toInt().coerceAtMost(100 * pieces))
            .setProgressTrackerIcon(IconCompat.createWithResource(context, run.task.look.icon)))
    }

    companion object {
        const val ID = 1
        const val CHANNEL = "task_runs"
        const val STOP = "dev.xkaper.tagalong.STOP_TASK"
        const val SHOW = "dev.xkaper.tagalong.SHOW_TASK"
        const val EXTRA_TASK = "task"
        const val RESULT_MILLIS = 8_000L
        private const val MAX_PIECES = 10
        private const val GREEN = 0xFF1F7A4D.toInt()

        /** Opens the app on this task. The app only shows it and never starts it because of this intent. */
        fun openIntent(context: Context, task: TaskDef): Intent = (context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent().setPackage(context.packageName))
            .setAction(SHOW).putExtra(EXTRA_TASK, TaskJson.encode(task))
    }
}

val LiveRun.problems: Int get() = log.count { it.second is StepOutcome.NeedsPermission || it.second is StepOutcome.Failed }

/** Keeps the phone from pausing a task that a tag started, for the three minutes Android allows, and shows how it goes. */
@AndroidEntryPoint
class TaskService : Service() {
    @Inject lateinit var runs: TaskRuns
    @Inject lateinit var launcher: Launcher
    @Inject lateinit var settings: SettingsStore
    private val scope = MainScope()
    private val notices by lazy { TaskNotices(this) }
    private var watch: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == TaskNotices.STOP) {
            runs.stop()
            if (watch?.isActive != true) { notices.clear(); stopSelf(startId) }
            return START_NOT_STICKY
        }
        val run = runs.current.value
        val first = if (run == null || run.running) notices.working(run ?: LiveRun(0, TaskDef("", "")), launcher.blocked.value) else notices.result(run)
        ServiceCompat.startForeground(this, TaskNotices.ID, first, if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0)
        watch?.cancel()
        if (run == null) { end(); stopSelf(startId); return START_NOT_STICKY }
        watch = scope.launch {
            combine(runs.current.filterNotNull(), launcher.blocked, ::Pair).conflate().transformWhile { emit(it); it.first.running }.collect { (r, blocked) ->
                // Android drops updates that come too fast, and the last one must not be lost.
                if (r.running) { notices.show(notices.working(r, blocked)); delay(250) } else finish(r)
            }
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private suspend fun finish(run: LiveRun) {
        if (!run.finished && !run.timedOut) return end()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        notices.finish(run, settings)
    }

    private fun end() = ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)

    /** Only a step that waited all this time for the user gets here, see [MAX_WAIT]. */
    override fun onTimeout(startId: Int) { runs.stop(timedOut = true) }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        /** Seconds of waiting that fit into Android's three minutes with room for the steps. A longer task runs in the app. */
        const val MAX_WAIT = 120L
        fun start(context: Context) = ContextCompat.startForegroundService(context, Intent(context, TaskService::class.java))
    }
}
