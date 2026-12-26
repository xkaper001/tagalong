// Pure Kotlin modules. No Android here, so an iPhone app could reuse them later.
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
}
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
dependencies {
    "implementation"(lib("serialization-json"))
    "testImplementation"(lib("junit"))
    "testImplementation"(lib("coroutines-test"))
}
