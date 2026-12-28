package dev.xkaper.tagalong.core.tasks

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class TasksTest {
    private fun act(id: String, vararg p: Pair<String, String>) = Step.Action(id, p.toMap())
    private val bedtime = TaskDef("1", "Bedtime", listOf(
        Step.If(Condition.TimeBetween(21 * 60, 1440),
            then = listOf(act("dnd", "on" to "1"), act("alarm", "time" to "405", "days" to "12345"), act("brightness", "level" to "10")),
            otherwise = listOf(act("timer", "minutes" to "20"))),
    ), look = TaskLook.Moon)

    private class Recorder(val outcome: (Step.Action) -> StepOutcome = { StepOutcome.Done }) : StepExecutor {
        val ran = mutableListOf<String>()
        override suspend fun run(action: Step.Action): StepOutcome { ran += action.action; return outcome(action) }
    }

    @Test fun `conditions choose the branch`() = runTest {
        for ((minute, expected) in listOf(22 * 60 to listOf("dnd", "alarm", "brightness"), 12 * 60 to listOf("timer"))) {
            val r = Recorder()
            TaskRunner(r) { Moment(minute, 1) }.run(bedtime).toList()
            assertEquals(expected, r.ran)
        }
    }

    @Test fun `time spans may cross midnight`() {
        val night = Condition.TimeBetween(22 * 60, 6 * 60)
        assertTrue(night.holds(Moment(23 * 60, 1))); assertTrue(night.holds(Moment(60, 1))); assertFalse(night.holds(Moment(720, 1)))
        assertFalse(Condition.Days(setOf(6, 7)).holds(Moment(0, 5)))
    }

    @Test fun `waits, repeats and failures`() = runTest {
        val r = Recorder { if (it.action == "wifi") StepOutcome.Failed("no") else StepOutcome.Done }
        val task = TaskDef("2", "t", listOf(Step.Repeat(3, listOf(act("wifi"), Step.Wait(2), act("flashlight")))))
        val events = TaskRunner(r) { Moment(0, 1) }.run(task).toList()
        assertEquals(List(3) { listOf("wifi", "flashlight") }.flatten(), r.ran)
        assertEquals(6000, currentTime)
        assertEquals(TaskEvent.Complete, events.last())
        assertEquals(3, events.count { it is TaskEvent.Finished && it.outcome is StepOutcome.Failed })
    }

    @Test fun `tasks survive the trip to a tag`() {
        assertEquals(bedtime, TaskJson.decode(TaskJson.encode(bedtime)))
        assertTrue("fits an NTAG215", TaskJson.encode(bedtime).length < 400)
    }

    @Test fun `hostile tasks are refused`() {
        val bad = listOf(
            TaskDef("x", "x", listOf(act("rm -rf"))),
            TaskDef("x", "x", listOf(Step.Wait(999999))),
            TaskDef("x", "x", listOf(Step.Repeat(1000, listOf(act("dnd"))))),
            TaskDef("x", "x", List(61) { act("dnd") }),
        )
        for (t in bad) assertNull(TaskJson.decode(TaskJson.encode(t)))
        var nested: Step = act("dnd"); repeat(5) { nested = Step.Repeat(1, listOf(nested)) }
        assertNull(TaskJson.decode(TaskJson.encode(TaskDef("x", "x", listOf(nested)))))
        assertNull(TaskJson.decode("nonsense")); assertNull(TaskJson.decode("[]"))
    }

    @Test fun `builder edits`() {
        val rows = TaskEditor.rows(bedtime.steps)
        assertEquals(6, rows.size); assertEquals(listOf(0, 1, 1, 1, 0, 1), rows.map { it.depth })
        val brightness = (rows[3] as Row.StepRow).path
        // Down from the end of "If" goes to the start of "Otherwise", and back.
        val (moved, at) = TaskEditor.move(bedtime.steps, brightness, down = true)
        assertEquals(listOf("brightness", "timer"), (moved[0] as Step.If).otherwise.map { (it as Step.Action).action })
        assertEquals(bedtime.steps, TaskEditor.move(moved, at, down = false).first)
        // Out of the block at the very end.
        val timer = (rows[5] as Row.StepRow).path
        val out = TaskEditor.move(bedtime.steps, timer, down = true).first
        assertEquals(2, out.size); assertEquals(act("timer", "minutes" to "20"), out[1])
        assertEquals(4, TaskEditor.rows(TaskEditor.remove(bedtime.steps, brightness)).size - 1)
        val added = TaskEditor.append(bedtime.steps, Slot(listOf(0 to Branch.Then)), Step.Wait(1))
        assertEquals(4, (added[0] as Step.If).then.size)
    }

    @Test fun `web request after switching off wifi is flagged`() {
        val hook = act("webhook", "url" to "https://a.example", "method" to "POST")
        assertTrue(TaskChecks.warnings(listOf(act("wifi", "on" to "0"), hook)).isNotEmpty())
        assertTrue(TaskChecks.warnings(listOf(act("airplane", "on" to "1"), hook)).isNotEmpty())
        for (a in listOf("wifi", "airplane")) assertTrue(a, TaskChecks.warnings(listOf(act(a, "on" to ActionRegistry.TOGGLE), hook)).isNotEmpty())
        assertTrue(TaskChecks.warnings(listOf(hook, act("wifi", "on" to "0"))).isEmpty())
        assertTrue(TaskChecks.warnings(listOf(act("wifi", "on" to "1"), hook)).isEmpty())
    }

    @Test fun `registry is consistent`() {
        assertEquals(ActionRegistry.all.size, ActionRegistry.all.map { it.id }.toSet().size)
        assertEquals(SystemSwitch.entries.toSet(), ActionRegistry.all.mapNotNull { it.switch }.toSet())
        for (a in ActionRegistry.all) {
            val missing = a.params.filter { it.required && it.default.isEmpty() }.map { it.key }.toSet()
            assertEquals(a.id, missing, ActionRegistry.problems(ActionRegistry.blank(a)))
        }
        for (v in listOf("0", "1", "2")) assertTrue(v, ActionRegistry.problems(act("flashlight", "on" to v)).isEmpty())
        assertEquals(setOf("on"), ActionRegistry.problems(act("flashlight", "on" to "3")))
        assertEquals(setOf("url"), ActionRegistry.problems(act("open_link", "url" to "http://a.example")))
    }

    @Test fun `steps and waiting are counted before a run`() {
        val a = act("flashlight", "on" to "2")
        val steps = listOf(a, Step.Repeat(3, listOf(a, Step.Wait(10))), Step.If(Condition.Days(setOf(1)), listOf(a, a, Step.Wait(5)), listOf(Step.Wait(60))))
        assertEquals(6L, steps.planned(Moment(0, 1))); assertEquals(4L, steps.planned(Moment(0, 2)))
        assertEquals(90L, steps.longestWait())
    }

    @Test fun `waits count as steps, conditions and loops do not`() {
        val light = Step.Action("torch")
        assertEquals(2, listOf(Step.Wait(30), light).shownCount())
        assertEquals(3, listOf(Step.Repeat(4, listOf(Step.Wait(1), light)), Step.If(Condition.Days(setOf(1)), listOf(light))).shownCount())
    }
}
