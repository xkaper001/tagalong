package dev.xkaper.tagalong.core.tasks

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Names are one letter because a whole task has to fit on a tag of a few hundred bytes. */
@Serializable
data class TaskDef(
    @SerialName("i") val id: String,
    @SerialName("n") val name: String,
    @SerialName("s") val steps: List<Step> = emptyList(),
    @SerialName("a") val askFirst: Boolean = false,
    @SerialName("l") val look: TaskLook = TaskLook.Bolt,
)

@Serializable
enum class TaskLook {
    @SerialName("b") Bolt, @SerialName("m") Moon, @SerialName("c") Car, @SerialName("w") Work, @SerialName("h") Home, @SerialName("s") Star,
}

@Serializable
sealed interface Step {
    @Serializable @SerialName("a")
    data class Action(@SerialName("k") val action: String, @SerialName("p") val params: Map<String, String> = emptyMap()) : Step

    @Serializable @SerialName("i")
    data class If(@SerialName("c") val condition: Condition, @SerialName("t") val then: List<Step> = emptyList(), @SerialName("e") val otherwise: List<Step> = emptyList()) : Step

    @Serializable @SerialName("w")
    data class Wait(@SerialName("s") val seconds: Int) : Step

    @Serializable @SerialName("r")
    data class Repeat(@SerialName("n") val times: Int, @SerialName("s") val steps: List<Step> = emptyList()) : Step
}

@Serializable
sealed interface Condition {
    /** Minutes after midnight. A span that crosses midnight, such as 22:00 to 06:00, is allowed. */
    @Serializable @SerialName("t")
    data class TimeBetween(@SerialName("f") val from: Int, @SerialName("u") val until: Int) : Condition

    /** 1 is Monday, 7 is Sunday. */
    @Serializable @SerialName("d")
    data class Days(@SerialName("d") val days: Set<Int>) : Condition
}

data class Moment(val minuteOfDay: Int, val dayOfWeek: Int)

fun Condition.holds(now: Moment): Boolean = when (this) {
    is Condition.TimeBetween -> if (from <= until) now.minuteOfDay in from until until else now.minuteOfDay >= from || now.minuteOfDay < until
    is Condition.Days -> now.dayOfWeek in days
}

object TaskJson {
    private val json = Json { ignoreUnknownKeys = true; classDiscriminator = "?" }
    const val MAX_STEPS = 60
    const val MAX_WAIT_SECONDS = 600
    const val MAX_REPEAT = 20
    private const val MAX_DEPTH = 4

    fun encode(task: TaskDef): String = json.encodeToString(TaskDef.serializer(), task)

    /**
     * Null when the text is not a task this app can run in full. Tasks can come from strangers' tags,
     * so unknown actions and oversized waits or loops are refused instead of skipped.
     */
    fun decode(text: String): TaskDef? {
        if (text.length > 20_000) return null
        val task = runCatching { json.decodeFromString(TaskDef.serializer(), text) }.getOrNull() ?: return null
        return task.takeIf { isAcceptable(it) }
    }

    fun isAcceptable(task: TaskDef): Boolean = count(task.steps) <= MAX_STEPS && task.steps.all { ok(it, 1) }

    private fun count(steps: List<Step>): Int = steps.sumOf {
        1 + when (it) { is Step.If -> count(it.then) + count(it.otherwise); is Step.Repeat -> count(it.steps); else -> 0 }
    }

    private fun ok(step: Step, depth: Int): Boolean = depth <= MAX_DEPTH && when (step) {
        is Step.Action -> ActionRegistry[step.action] != null
        is Step.Wait -> step.seconds in 0..MAX_WAIT_SECONDS
        is Step.Repeat -> step.times in 1..MAX_REPEAT && step.steps.all { ok(it, depth + 1) }
        is Step.If -> (step.then + step.otherwise).all { ok(it, depth + 1) } && when (val c = step.condition) {
            is Condition.TimeBetween -> c.from in 0..1439 && c.until in 0..1440
            is Condition.Days -> c.days.all { it in 1..7 }
        }
    }
}

/** How many steps a task has for its user: actions and waits, but not the conditions and loops around them. */
fun List<Step>.shownCount(): Int = sumOf {
    when (it) { is Step.Action, is Step.Wait -> 1; is Step.If -> it.then.shownCount() + it.otherwise.shownCount(); is Step.Repeat -> it.steps.shownCount() }
}

/** Every action in a task, however deep, in the order they appear. */
fun List<Step>.allActions(): List<Step.Action> = flatMap {
    when (it) {
        is Step.Action -> listOf(it)
        is Step.If -> it.then.allActions() + it.otherwise.allActions()
        is Step.Repeat -> it.steps.allActions()
        is Step.Wait -> emptyList()
    }
}
