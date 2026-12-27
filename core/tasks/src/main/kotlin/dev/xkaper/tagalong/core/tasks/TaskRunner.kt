package dev.xkaper.tagalong.core.tasks

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow

/** What really happened. "Done" is only for changes that were checked or that Android confirmed. */
sealed interface StepOutcome {
    data object Done : StepOutcome
    /** A system page or another app is open. The user finishes there. */
    data object OpenedPage : StepOutcome
    /** The command was sent, but this phone does not let apps check the result. */
    data object Unconfirmed : StepOutcome
    data class NeedsPermission(val need: Need) : StepOutcome
    data class Failed(val reason: String = "") : StepOutcome
}

interface StepExecutor {
    suspend fun run(action: Step.Action): StepOutcome
}

sealed interface TaskEvent {
    data class Started(val action: Step.Action, val number: Int) : TaskEvent
    data class Finished(val action: Step.Action, val number: Int, val outcome: StepOutcome) : TaskEvent
    data class Waiting(val seconds: Int) : TaskEvent
    data object Complete : TaskEvent
}

/** How many actions these steps will run when they start [now]. */
fun List<Step>.planned(now: Moment): Long = sumOf {
    when (it) {
        is Step.Action -> 1L
        is Step.If -> (if (it.condition.holds(now)) it.then else it.otherwise).planned(now)
        is Step.Repeat -> it.times * it.steps.planned(now)
        is Step.Wait -> 0L
    }
}

/** The most seconds these steps can spend waiting. */
fun List<Step>.longestWait(): Long = sumOf {
    when (it) {
        is Step.Action -> 0L
        is Step.If -> maxOf(it.then.longestWait(), it.otherwise.longestWait())
        is Step.Repeat -> it.times * it.steps.longestWait()
        is Step.Wait -> it.seconds.toLong()
    }
}

/** Runs steps in order. A step that fails is reported and the rest still run. */
class TaskRunner(private val executor: StepExecutor, private val now: () -> Moment) {
    fun run(task: TaskDef): Flow<TaskEvent> = flow {
        var number = 0
        suspend fun FlowCollector<TaskEvent>.steps(list: List<Step>) {
            for (step in list) when (step) {
                is Step.Action -> {
                    val n = ++number
                    emit(TaskEvent.Started(step, n))
                    emit(TaskEvent.Finished(step, n, executor.run(step)))
                }
                is Step.If -> steps(if (step.condition.holds(now())) step.then else step.otherwise)
                is Step.Wait -> { emit(TaskEvent.Waiting(step.seconds)); delay(step.seconds * 1000L) }
                is Step.Repeat -> repeat(step.times) { steps(step.steps) }
            }
        }
        steps(task.steps)
        emit(TaskEvent.Complete)
    }
}
