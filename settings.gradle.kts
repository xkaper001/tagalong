pluginManagement {
    includeBuild("build-logic")
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "Tagalong"

include(":app")
include(":core:ndef", ":core:chips", ":core:tasks")
include(":core:nfc", ":core:data", ":core:designsystem", ":core:system", ":core:privileged", ":core:analytics")
include(
    ":feature:scan", ":feature:tag", ":feature:write", ":feature:tasks",
    ":feature:library", ":feature:tools", ":feature:card", ":feature:settings",
)
