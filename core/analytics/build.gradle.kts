plugins {
    id("tagalong.library")
    id("tagalong.hilt")
}
android { namespace = "dev.xkaper.tagalong.core.analytics" }
dependencies { implementation(libs.posthog.android) }
