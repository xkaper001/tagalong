package dev.xkaper.tagalong.app

import dev.xkaper.tagalong.core.analytics.Analytics
import dev.xkaper.tagalong.core.designsystem.Route
import dev.xkaper.tagalong.core.nfc.BenchState
import dev.xkaper.tagalong.core.nfc.TagWorkbench

/** The name of a place without its arguments, which can hold a whole task. Text made by the compiler, so shrinking keeps it. */
internal val Route.screenName get() = toString().substringBefore('(')

/** Counts what tags were used for and how it went, never what was on them. */
internal suspend fun reportTagJobs(bench: TagWorkbench, analytics: Analytics) {
    bench.state.collect { s ->
        when (s) {
            is BenchState.Done -> analytics.tagJob(s.job.kind.name, "done")
            is BenchState.Failed -> analytics.tagJob(s.job.kind.name, "failed", s.problem.name)
            is BenchState.Interrupted -> analytics.tagJob(s.job.kind.name, "interrupted")
            else -> Unit
        }
    }
}
