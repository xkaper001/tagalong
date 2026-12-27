package dev.xkaper.tagalong.core.analytics

import com.posthog.PostHogEvent

/** The last stop before an event leaves the phone. Only events and properties listed here get through. */
internal object Scrub {
    const val TAG_JOB = "tag_job"
    private const val EXCEPTION = "\$exception"
    private const val EXCEPTIONS = "\$exception_list"

    private val events = setOf("\$screen", TAG_JOB, EXCEPTION, "Application Installed", "Application Updated", "Application Opened", "Application Backgrounded")

    private val properties = setOf(
        "\$screen_name", "kind", "outcome", "problem",
        "from_background", "version", "build", "previous_version", "previous_build",
        "\$app_build", "\$app_name", "\$app_namespace", "\$app_version", "\$app_language", "\$locale",
        "\$device_manufacturer", "\$device_model", "\$device_type", "\$is_emulator", "\$is_sideloaded", "\$os_name", "\$os_version",
        "\$screen_density", "\$screen_height", "\$screen_width",
        "\$lib", "\$lib_version", "\$session_id", "\$geoip_disable", "\$process_person_profile",
        "\$exception_level", EXCEPTIONS,
    )

    fun clean(event: PostHogEvent): PostHogEvent? {
        if (event.event !in events) return null
        val all = event.properties ?: return event
        all.keys.retainAll(properties)
        // Not an ID, a place: PostHog must not work one out from the internet address.
        all["\$geoip_disable"] = true
        all[EXCEPTIONS]?.let { all[EXCEPTIONS] = withoutMessages(it) }
        return event
    }

    /** The message of an error can quote what was being read, such as text from a tag. Its type and place in the code are enough. */
    private fun withoutMessages(list: Any): Any = (list as? List<*>).orEmpty().map { item -> (item as? Map<*, *>).orEmpty().filterKeys { it != "value" } }
}
