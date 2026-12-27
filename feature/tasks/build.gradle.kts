plugins { id("tagalong.feature") }
android { namespace = "dev.xkaper.tagalong.feature.tasks" }
dependencies {
    implementation(project(":core:system"))
    implementation(libs.androidx.core)
}
