import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("tagalong.compose")
    id("tagalong.hilt")
    id("tagalong.screenshots")
}

// Your own release key. Copy keystore.properties.example to keystore.properties and fill it in.
val signing = Properties().apply { rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use(::load) }

android {
    tagalongDefaults()
    namespace = "dev.xkaper.tagalong.app"
    defaultConfig {
        // RecordCodec.EXTERNAL_DOMAIN and the nfc path in the manifest repeat this ID. Never change one without the others.
        applicationId = "dev.xkaper.tagalong"
        targetSdk = Sdk.TARGET
        versionCode = 1
        versionName = "1.0.0"
    }
    flavorDimensions += "power"
    productFlavors {
        // With Shizuku and root for direct switches. For installing outside Google Play.
        create("full") { dimension = "power" }
        // Without them. For Google Play.
        create("play") { dimension = "power" }
    }
    signingConfigs {
        if (signing.isNotEmpty()) create("release") {
            storeFile = rootProject.file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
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
