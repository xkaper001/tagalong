plugins { id("tagalong.feature") }
android { namespace = "dev.xkaper.tagalong.feature.settings" }
dependencies {
    implementation(project(":core:system"))
    implementation(project(":core:analytics"))
}
