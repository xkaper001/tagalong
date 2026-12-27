plugins {
    id("tagalong.library")
    id("tagalong.hilt")
}
android { namespace = "dev.xkaper.tagalong.core.system" }
dependencies {
    implementation(project(":core:tasks"))
    implementation(libs.androidx.core)
    testImplementation(libs.robolectric)
}
