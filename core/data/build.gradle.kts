plugins {
    id("tagalong.library")
    id("tagalong.hilt")
}
android { namespace = "dev.xkaper.tagalong.core.data" }
ksp { arg("room.schemaLocation", "$projectDir/schemas") }
dependencies {
    implementation(project(":core:ndef"))
    implementation(project(":core:chips"))
    implementation(project(":core:tasks"))
    implementation(project(":core:nfc"))
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.ktor.core)
    implementation(libs.ktor.android)
    implementation(libs.androidx.core)
    testImplementation(libs.robolectric)
}
tasks.withType<Test>().configureEach { maxHeapSize = "2g" }
