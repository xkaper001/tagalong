plugins { id("tagalong.feature") }
android { namespace = "dev.xkaper.tagalong.feature.tools" }
dependencies {
    implementation(project(":core:system"))
    implementation(libs.androidx.core)
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.compose)
    implementation(libs.zxing.core)
    testImplementation(libs.junit)
}
