plugins {
    id("tagalong.library")
    id("tagalong.compose")
    id("tagalong.hilt")
}
dependencies {
    "implementation"(project(":core:ndef"))
    "implementation"(project(":core:chips"))
    "implementation"(project(":core:tasks"))
    "implementation"(project(":core:nfc"))
    "implementation"(project(":core:data"))
    "implementation"(project(":core:designsystem"))
    "implementation"(lib("lifecycle-runtime-compose"))
    "implementation"(lib("lifecycle-viewmodel-compose"))
    "implementation"(lib("hilt-viewmodel-compose"))
    "implementation"(lib("androidx-activity-compose"))
}

// The screens are tested together in :app.
tasks.withType<Test>().configureEach { failOnNoDiscoveredTests = false }
