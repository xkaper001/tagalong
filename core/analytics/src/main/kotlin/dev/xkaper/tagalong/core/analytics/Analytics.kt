package dev.xkaper.tagalong.core.analytics

/**
 * Counts how the app is used. Callers pass fixed names from the code only, never anything from a tag or typed by the user.
 * The privacy policy in site/public/privacy.html describes what is sent, so change both together.
 */
interface Analytics {
    /** The random ID of this installation. Null when nothing is sent. */
    val id: String?
    fun screen(name: String)
    /** A job with a tag came to an end. [kind], [outcome] and [problem] are names of enum values. */
    fun tagJob(kind: String, outcome: String, problem: String? = null)
}

/** For debug builds and tests: sends nothing. */
object NoAnalytics : Analytics {
    override val id: String? = null
    override fun screen(name: String) = Unit
    override fun tagJob(kind: String, outcome: String, problem: String?) = Unit
}
