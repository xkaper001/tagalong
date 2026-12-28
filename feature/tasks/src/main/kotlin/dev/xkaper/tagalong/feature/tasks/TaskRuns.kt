package dev.xkaper.tagalong.feature.tasks

import dev.xkaper.tagalong.core.tasks.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

/** A task at work, or the last one that was. Neither [running] nor [finished] means it was stopped. */
data class LiveRun(
    val id: Long, val task: TaskDef, /** How many actions it will run. */ val planned: Long = 0,
    /** What happened, in order. */
    val log: List<Pair<Step.Action, StepOutcome?>> = emptyList(),
    val waiting: Int? = null, /** When the wait is over, in clock time. */ val waitingUntil: Long = 0,
    val running: Boolean = true, val finished: Boolean = false, /** Android ended it, not the user. */ val timedOut: Boolean = false,
)

/** Runs tasks for the whole app, so one that a tag started goes on without a screen and any screen can show it. One at a time. */
@Singleton
class TaskRuns @Inject constructor(executor: StepExecutor) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val runner = TaskRunner(executor, ::now)
    private val _current = MutableStateFlow<LiveRun?>(null)
    val current: StateFlow<LiveRun?> = _current.asStateFlow()
    private var job: Job? = null
    private var last = 0L
    private var forApp: String? = null

    /**
     * A task from a tag that cannot run unseen, for the app to run on its screen. Kept here and not in the intent,
     * so that no other app can start the user's tasks by opening ours.
     */
    fun leaveForApp(task: TaskDef) { forApp = TaskJson.encode(task) }
    /** True once for a task that was left by [leaveForApp]. */
    fun takeForApp(json: String): Boolean = (forApp == json).also { forApp = null }

    private fun now() = Calendar.getInstance().let { Moment(it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE), (it.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1) }

    /** Replaces a task that is still running. Returns the ID of the run. */
    fun start(task: TaskDef): Long {
        job?.cancel()
        val id = ++last
        _current.value = LiveRun(id, task, task.steps.planned(now()))
        job = scope.launch { runner.run(task).collect { e -> _current.update { r -> if (r?.id != id) r else when (e) {
            is TaskEvent.Started -> r.copy(log = r.log + (e.action to null), waiting = null)
            is TaskEvent.Finished -> r.copy(log = r.log.dropLast(1) + (e.action to e.outcome))
            is TaskEvent.Waiting -> r.copy(waiting = e.seconds, waitingUntil = System.currentTimeMillis() + e.seconds * 1000L)
            TaskEvent.Complete -> r.copy(running = false, finished = true, waiting = null)
        } } } }
        return id
    }

    fun stop(timedOut: Boolean = false) {
        job?.cancel()
        _current.update { if (it?.running == true) it.copy(running = false, waiting = null, timedOut = timedOut) else it }
    }
}
