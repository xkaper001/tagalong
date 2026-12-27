import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("tagalong.compose")
    id("tagalong.hilt")
    id("tagalong.screenshots")
}

// The upload key. On this computer it comes from keystore.properties, on GitHub from the environment. See docs/RELEASING.md.
val signingFile = Properties().apply { rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use(::load) }
fun signing(name: String): String? = providers.environmentVariable("TAGALONG_" + name.replace(Regex("[A-Z]")) { "_" + it.value }.uppercase()).orNull?.ifEmpty { null }
    ?: signingFile.getProperty(name)?.ifEmpty { null }

// The one place for the version. Google Play needs a higher code for every upload, and 1.2.3 becomes 10203.
val appVersion = providers.gradleProperty("tagalong.version").get()
val appVersionCode = appVersion.split(".").map { it.toInt() }.also { require(it.size == 3 && it[1] < 100 && it[2] < 100) { "tagalong.version must look like 1.2.3" } }
    .let { (major, minor, patch) -> major * 10_000 + minor * 100 + patch }

android {
    tagalongDefaults()
    namespace = "dev.xkaper.tagalong.app"
    defaultConfig {
        // RecordCodec.EXTERNAL_DOMAIN and the nfc path in the manifest repeat this ID. Never change one without the others.
        applicationId = "dev.xkaper.tagalong"
        targetSdk = Sdk.TARGET
        versionCode = appVersionCode
        versionName = appVersion
    }
    flavorDimensions += "power"
    productFlavors {
        // With Shizuku and root for direct switches. For installing outside Google Play.
        create("full") { dimension = "power" }
        // Without them. For Google Play.
        create("play") { dimension = "power" }
    }
    signingConfigs {
        signing("storeFile")?.let { file ->
            create("release") {
                storeFile = rootProject.file(file)
                storePassword = signing("storePassword")
                keyAlias = signing("keyAlias")
                keyPassword = signing("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without your own key the release build is signed with the debug key, only so it can be installed for testing.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    buildFeatures.buildConfig = true
    androidResources.generateLocaleConfig = false
    dependenciesInfo { includeInApk = false; includeInBundle = false }
    packaging.resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/9/previous-compilation-data.bin", "DebugProbesKt.bin")
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    listOf("ndef", "chips", "tasks", "nfc", "data", "designsystem", "system", "analytics").forEach { implementation(project(":core:$it")) }
    listOf("scan", "tag", "write", "tasks", "library", "tools", "card", "settings").forEach { implementation(project(":feature:$it")) }
    "fullImplementation"(project(":core:privileged"))
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.viewmodel.navigation3)
    implementation(libs.navigation3.runtime)
    implementation(libs.navigation3.ui)
    implementation(libs.serialization.json)
    implementation(libs.coroutines.android)
    implementation(libs.profileinstaller)
    testImplementation(libs.junit)
}

// Hilt 2.61 ships a reader for Kotlin 2.4 classes. This gives it the matching one for the Kotlin version in use.
configurations.configureEach {
    if (name.startsWith("hiltAnnotationProcessor") || name.startsWith("ksp")) resolutionStrategy.force(libs.kotlin.metadata.get())
}

// Screens and flows run side by side.
tasks.withType<Test>().configureEach { maxParallelForks = 3 }
