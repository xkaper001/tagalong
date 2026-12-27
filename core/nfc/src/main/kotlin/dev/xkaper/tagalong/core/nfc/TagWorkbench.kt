package dev.xkaper.tagalong.core.nfc

import dev.xkaper.tagalong.core.ndef.toHex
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
    data class Failed(val job: TagJob, val problem: Problem, val mayHaveChanged: Boolean, val detail: Int = 0) : BenchState {
        /** The problems whose message says to touch the same tag again. All others wait for Try again. */
        val repeatsOnTouch get() = job.writes && (problem == Problem.CheckFailed || problem == Problem.NotLocked || problem == Problem.Refused && mayHaveChanged)
    }
}

/**
 * Gives each tag to whoever is waiting for it. Work runs on [scope], never on the main thread.
 *
 * [restMillis] keeps a tag that just had its job from getting another one by itself. On the first test phone Android
 * reported a tag again about 1.4 seconds after a job, held still or barely lifted, which wiped results off the screen
 * and ran freshly written tasks. So the same serial number is ignored until it has not been reported for [restMillis].
 * Every ignored report starts that time again, so a tag that stays on the phone stays ignored, however often it is reported.
 * A job the user starts, also with Try again, takes any tag at once. [clock] only ever moves forward, in milliseconds.
 */
class TagWorkbench(
    private val scope: CoroutineScope, private val now: () -> Long = System::currentTimeMillis,
    private val restMillis: Long = 0, private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val _state = MutableStateFlow<BenchState>(BenchState.Idle)
    val state: StateFlow<BenchState> = _state.asStateFlow()

    /** Builds the job for a tag that nobody asked for. Null ignores it. */
    @Volatile var idleJob: (() -> TagJob?)? = null
    private var running: Job? = null
    private var session: TagSession? = null

    /** The tag of the last finished job, and when it was last reported. */
    private var rested: Pair<String, Long>? = null
    private fun rest(tag: TagSession) { rested = tag.identity.uid.toHex() to clock() }
    private fun isResting(tag: TagSession) = rested?.let { (uid, at) -> uid == tag.identity.uid.toHex() && clock() - at < restMillis } == true
    private var failedUid: ByteArray? = null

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

    /** For a tag that is used without a job here. False when it only stayed on the phone since its last use. */
    @Synchronized fun claim(tag: TagSession): Boolean = !isResting(tag).also { rest(tag) }

    @Synchronized fun onTag(tag: TagSession) {
        val current = _state.value
        if (current is BenchState.Working) { tag.close(); return }
        val asked = (current as? BenchState.Waiting)?.job ?: (current as? BenchState.Interrupted)?.job
        if (asked == null && isResting(tag)) { rest(tag); tag.close(); return }
        val job = asked
            ?: (current as? BenchState.Failed)?.takeIf { it.repeatsOnTouch && tag.identity.uid.contentEquals(failedUid) }?.job
            ?: idleJob?.invoke() ?: run { tag.close(); return }
        session = tag
        _state.value = BenchState.Working(job, null)
        running = scope.launch {
            fun set(next: BenchState) = synchronized(this@TagWorkbench) {
                if (session !== tag) return@synchronized
                if (next is BenchState.Done || next is BenchState.Failed) rest(tag)
                failedUid = tag.identity.uid.takeIf { next is BenchState.Failed }
                _state.value = next
            }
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
        // A stopped job leaves its tag on the phone too.
        if (_state.value is BenchState.Working) session?.let(::rest)
        session = null
        running?.cancel()
        running = null
    }
}
