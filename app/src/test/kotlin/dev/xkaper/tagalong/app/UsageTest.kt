package dev.xkaper.tagalong.app

import dev.xkaper.tagalong.core.analytics.Analytics
import dev.xkaper.tagalong.core.chips.ChipModel
import dev.xkaper.tagalong.core.designsystem.Route
import dev.xkaper.tagalong.core.nfc.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class UsageTest {
    @Test fun `a screen name never holds what the screen shows`() {
        assertEquals("RunTask", Route.RunTask("tap:{\"name\":\"Secret (home)\"}").screenName)
        assertEquals("Scan", Route.Scan.screenName)
        assertEquals("Tag", Route.Tag(savedId = 7).screenName)
    }

    @Test fun `jobs are counted by kind and outcome only`() = runBlocking {
        val sent = java.util.concurrent.CopyOnWriteArrayList<List<String?>>()
        val analytics = object : Analytics {
            override val id: String? = null
            override fun screen(name: String) = Unit
            override fun tagJob(kind: String, outcome: String, problem: String?) { sent += listOf(kind, outcome, problem) }
        }
        val scope = CoroutineScope(Dispatchers.Default); val bench = TagWorkbench(scope)
        val watch = launch(Dispatchers.Unconfined) { reportTagJobs(bench, analytics) }
        val tag = FakeTag(ChipModel.Ntag213, byteArrayOf(4, 1, 2, 3, 4, 5, 6))
        for ((job, end) in listOf(TagJob(JobKind.Read) { _, _ -> "secret" } to "done", TagJob(JobKind.Write, writes = true) { _, _ -> throw TagProblemException(Problem.TooLarge) } to "failed")) {
            bench.start(job); bench.onTag(FakeTagSession(tag))
            withTimeout(5_000) { bench.state.first { it is BenchState.Done || it is BenchState.Failed }; while (sent.lastOrNull()?.get(1) != end) kotlinx.coroutines.delay(5) }
        }
        watch.cancel()
        assertEquals(listOf(listOf("Read", "done", null), listOf("Write", "failed", "TooLarge")), sent.toList())
    }
}
