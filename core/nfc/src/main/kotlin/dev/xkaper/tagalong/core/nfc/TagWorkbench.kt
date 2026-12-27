package dev.xkaper.tagalong.core.nfc

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class NfcStatus { On, Off, Missing }

/** What the next tag is for. */
enum class JobKind { Read, Write, Copy, Batch, Erase, Format, Wipe, Restore, EditBytes, SetPassword, RemovePassword, Lock, MirrorLink, Counter, Inspect, Console, Antenna, Keys, Transit }

/**
 * Work that waits for a tag. [writes] picks the right words when the tag moves away.
 * [run] gets the tag operations and the raw session.
 */
class TagJob(
    val kind: JobKind,
    val writes: Boolean = false,
    val recordCount: Int = 0,
    val run: suspend (TagOperations, TagSession) -> Any?,
)

sealed interface BenchState {
    data object Idle : BenchState
    data class Waiting(val job: TagJob) : BenchState
    data class Working(val job: TagJob, val progress: TagProgress?) : BenchState
    data class Done(val job: TagJob, val result: Any?) : BenchState
    /** The tag moved. [mayHaveChanged] is true only when a write had started. */
    data class Interrupted(val job: TagJob, val progress: TagProgress?, val mayHaveChanged: Boolean) : BenchState
    data class Failed(val job: TagJob, val problem: Problem, val mayHaveChanged: Boolean, val detail: Int = 0) : BenchState
}

/** Gives each tag to whoever is waiting for it. Work runs on [scope], never on the main thread. */
class TagWorkbench(private val scope: CoroutineScope, private val now: () -> Long = System::currentTimeMillis) {
    private val _state = MutableStateFlow<BenchState>(BenchState.Idle)
    val state: StateFlow<BenchState> = _state.asStateFlow()

    /** Builds the job for a tag that nobody asked for. Null ignores it. */
    @Volatile var idleJob: (() -> TagJob?)? = null
    private var running: Job? = null
    private var session: TagSession? = null

    @Synchronized fun start(job: TagJob) {
        stopRunning()
        _state.value = BenchState.Waiting(job)
    }

    /** Waits for a tag again with the same job, after an interruption or a problem. */
    @Synchronized fun retry() {
        val job = when (val s = _state.value) {
            is BenchState.Interrupted -> s.job
            is BenchState.Failed -> s.job
            is BenchState.Done -> s.job
            else -> return
        }
        _state.value = BenchState.Waiting(job)
    }

    @Synchronized fun cancel() {
        stopRunning()
        _state.value = BenchState.Idle
    }

    /** Cancels only when [job] is still the current one, so a closing screen cannot stop the next screen's work. */
    @Synchronized fun cancel(job: TagJob) {
        val current = when (val s = _state.value) {
            BenchState.Idle -> null
            is BenchState.Waiting -> s.job; is BenchState.Working -> s.job; is BenchState.Done -> s.job
            is BenchState.Interrupted -> s.job; is BenchState.Failed -> s.job
        }
        if (current === job) cancel()
    }

    @Synchronized fun onTag(tag: TagSession) {
        val current = _state.value
        if (current is BenchState.Working) { tag.close(); return }
        val job = (current as? BenchState.Waiting)?.job
            ?: (current as? BenchState.Interrupted)?.job
            ?: idleJob?.invoke() ?: run { tag.close(); return }
        session = tag
        _state.value = BenchState.Working(job, null)
        running = scope.launch {
            fun set(next: BenchState) = synchronized(this@TagWorkbench) { if (session === tag) _state.value = next }
            var progress: TagProgress? = null
            val operations = TagOperations(tag, now) { progress = it; set(BenchState.Working(job, it)) }
            try {
                val result = job.run(operations, tag)
                set(BenchState.Done(job, result))
            } catch (e: CancellationException) {
                throw e
            } catch (_: TagLostException) {
                set(BenchState.Interrupted(job, progress, operations.changedSomething))
            } catch (e: TagProblemException) {
                set(BenchState.Failed(job, e.problem, operations.changedSomething, e.detail))
            } catch (_: TagRefusedException) {
                set(BenchState.Failed(job, Problem.Refused, operations.changedSomething))
            } catch (_: IllegalArgumentException) {
                set(BenchState.Failed(job, Problem.Unsupported, operations.changedSomething))
            } catch (_: IllegalStateException) {
                set(BenchState.Failed(job, Problem.SetupLocked, operations.changedSomething))
            } finally {
                tag.close()
            }
        }
    }

    private fun stopRunning() {
        session = null
        running?.cancel()
        running = null
    }
}
