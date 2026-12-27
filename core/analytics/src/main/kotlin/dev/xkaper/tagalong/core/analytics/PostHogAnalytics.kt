package dev.xkaper.tagalong.core.analytics

import android.app.Application
import com.posthog.PersonProfiles
import com.posthog.PostHog
import com.posthog.android.PostHogAndroid
import com.posthog.android.PostHogAndroidConfig

/** Sends to the TagAlong project at PostHog, in the US. The key only allows sending, so it may be public. */
class PostHogAnalytics(app: Application) : Analytics {
    init {
        val config = PostHogAndroidConfig(PROJECT_TOKEN, HOST).apply {
            // Screens are reported by name below. The automatic ways would send window titles, links and touched elements.
            captureScreenViews = false
            captureDeepLinks = false
            captureElementInteractions = false
            capturePushNotificationSubscriptions = false
            capturePushNotificationOpened = false
            sessionReplay = false
            surveys = false
            preloadFeatureFlags = false
            sendFeatureFlagEvent = false
            disableGeoIp = true
            // With a profile for each random ID, everything of one installation can be deleted on request.
            personProfiles = PersonProfiles.ALWAYS
            errorTrackingConfig.autoCapture = true
            addBeforeSend { Scrub.clean(it) }
        }
        PostHogAndroid.setup(app, config)
    }

    override val id: String? get() = PostHog.distinctId().ifBlank { null }
    override fun screen(name: String) = PostHog.screen(name)
    override fun tagJob(kind: String, outcome: String, problem: String?) =
        PostHog.capture(Scrub.TAG_JOB, properties = buildMap { put("kind", kind); put("outcome", outcome); problem?.let { put("problem", it) } })

    private companion object {
        const val PROJECT_TOKEN = "phc_mtCSa4kSKfv4c9ykzdnYCcHYcBArrAN6csa5MiqRBXRM"
        const val HOST = "https://us.i.posthog.com"
    }
}
