// Shizuku and root. Only the "full" flavor of the app includes this module.
plugins {
    id("tagalong.library")
    id("tagalong.hilt")
}
android {
    namespace = "dev.xkaper.tagalong.core.privileged"
    buildFeatures.aidl = true
    defaultConfig.consumerProguardFiles("consumer-rules.pro")
}
dependencies {
    implementation(project(":core:tasks"))
    implementation(project(":core:system"))
    implementation(project(":core:data"))
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
}
