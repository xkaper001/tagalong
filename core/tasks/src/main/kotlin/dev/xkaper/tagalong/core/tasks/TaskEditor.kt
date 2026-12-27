package dev.xkaper.tagalong.core.tasks

enum class Branch { Main, Then, Otherwise, Body }

/** Where a step sits: which list, reached through its parents, and the place in that list. */
data class StepPath(val parents: List<Pair<Int, Branch>> = emptyList(), val index: Int)

/** One line in the builder. */
sealed interface Row {
    val depth: Int
    data class StepRow(val path: StepPath, val step: Step, override val depth: Int) : Row
    data class OtherwiseRow(val path: StepPath, override val depth: Int) : Row
}

/** A place where a new step can go. */
data class Slot(val parents: List<Pair<Int, Branch>> = emptyList())

object TaskEditor {
    fun rows(steps: List<Step>, parents: List<Pair<Int, Branch>> = emptyList(), depth: Int = 0): List<Row> = steps.flatMapIndexed { i, step ->
        val path = StepPath(parents, i)
        val own = Row.StepRow(path, step, depth)
        when (step) {
            is Step.If -> listOf(own) + rows(step.then, parents + (i to Branch.Then), depth + 1) +
                Row.OtherwiseRow(path, depth) + rows(step.otherwise, parents + (i to Branch.Otherwise), depth + 1)
            is Step.Repeat -> listOf(own) + rows(step.steps, parents + (i to Branch.Body), depth + 1)
            else -> listOf(own)
        }
    }

    fun get(steps: List<Step>, path: StepPath): Step? = list(steps, path.parents)?.getOrNull(path.index)

    fun append(steps: List<Step>, slot: Slot, step: Step): List<Step> = edit(steps, slot.parents) { it + step }

    fun replace(steps: List<Step>, path: StepPath, step: Step): List<Step> =
        edit(steps, path.parents) { l -> l.mapIndexed { i, s -> if (i == path.index) step else s } }

    fun remove(steps: List<Step>, path: StepPath): List<Step> = edit(steps, path.parents) { l -> l.filterIndexed { i, _ -> i != path.index } }

    /**
     * Moves a step one line. At the end of a branch it steps out of it or into the next one,
     * so dragging can carry an action from "If" to "Otherwise".
     */
    fun move(steps: List<Step>, path: StepPath, down: Boolean): Pair<List<Step>, StepPath> {
        val here = list(steps, path.parents) ?: return steps to path
        val step = here.getOrNull(path.index) ?: return steps to path
        val next = path.index + if (down) 1 else -1
        if (next in here.indices) {
            val swapped = edit(steps, path.parents) { l -> l.toMutableList().also { it[path.index] = it[next]; it[next] = step } }
            return swapped to path.copy(index = next)
        }
        val (parentIndex, branch) = path.parents.lastOrNull() ?: return steps to path
        val above = path.parents.dropLast(1)
        val without = remove(steps, path)
        if (branch == Branch.Then && down) return insert(without, StepPath(above + (parentIndex to Branch.Otherwise), 0), step)
        if (branch == Branch.Otherwise && !down) {
            val parents = above + (parentIndex to Branch.Then)
            return insert(without, StepPath(parents, list(without, parents)?.size ?: 0), step)
        }
        return insert(without, StepPath(above, if (down) parentIndex + 1 else parentIndex), step)
    }

    private fun insert(steps: List<Step>, at: StepPath, step: Step) =
        edit(steps, at.parents) { l -> l.toMutableList().also { it.add(at.index.coerceIn(0, l.size), step) } } to at

    private fun list(steps: List<Step>, parents: List<Pair<Int, Branch>>): List<Step>? {
        var current = steps
        for ((i, branch) in parents) current = when (val s = current.getOrNull(i)) {
            is Step.If -> if (branch == Branch.Then) s.then else s.otherwise
            is Step.Repeat -> s.steps
            else -> return null
        }
        return current
    }

    private fun edit(steps: List<Step>, parents: List<Pair<Int, Branch>>, change: (List<Step>) -> List<Step>): List<Step> {
        val (i, branch) = parents.firstOrNull() ?: return change(steps)
        val rest = parents.drop(1)
        return steps.mapIndexed { index, s ->
            if (index != i) s else when (s) {
                is Step.If -> if (branch == Branch.Then) s.copy(then = edit(s.then, rest, change)) else s.copy(otherwise = edit(s.otherwise, rest, change))
                is Step.Repeat -> s.copy(steps = edit(s.steps, rest, change))
                else -> s
            }
        }
    }
}

enum class TaskWarning { ConnectionLostBeforeWebRequest }

object TaskChecks {
    /** Steps that need the internet after a step that switches it off, or may do so with a toggle. Branches are read as if all of them ran. */
    fun warnings(steps: List<Step>): Set<TaskWarning> {
        var cut = false
        for (a in steps.allActions()) {
            val on = a.params["on"]
            when (a.action) {
                "wifi", "mobile_data" -> cut = on != ActionRegistry.ON
                "airplane" -> cut = on != ActionRegistry.OFF
                "webhook" -> if (cut) return setOf(TaskWarning.ConnectionLostBeforeWebRequest)
            }
        }
        return emptySet()
    }
}
