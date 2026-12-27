plugins {
    id("tagalong.library")
    id("tagalong.compose")
    id("tagalong.screenshots")
}
android { namespace = "dev.xkaper.tagalong.core.designsystem" }
dependencies {
    api(libs.graphics.shapes)
    api(libs.navigation3.runtime)
    api(project(":core:ndef"))
    implementation(libs.androidx.core)
    implementation(libs.lifecycle.runtime.compose)
}
