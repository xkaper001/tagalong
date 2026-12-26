plugins { id("org.jetbrains.kotlin.plugin.compose") }
extensions.findByType(com.android.build.api.dsl.CommonExtension::class.java)!!.buildFeatures.compose = true
dependencies {
    "implementation"(platform(lib("compose-bom")))
    "implementation"(lib("compose-ui"))
    "implementation"(lib("compose-foundation"))
    "implementation"(lib("compose-material3"))
    "implementation"(lib("compose-tooling-preview"))
    "debugImplementation"(lib("compose-tooling"))
}
