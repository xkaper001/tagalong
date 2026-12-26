plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.serialization")
}
extensions.configure<com.android.build.api.dsl.LibraryExtension> { tagalongDefaults() }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    "implementation"(lib("serialization-json"))
    "implementation"(lib("coroutines-android"))
    "testImplementation"(lib("junit"))
    "testImplementation"(lib("coroutines-test"))
}
