// Draws real Compose screens on the computer with Robolectric, so they can be compared with design/.
dependencies {
    "testImplementation"(platform(lib("compose-bom")))
    "testImplementation"(lib("robolectric"))
    "testImplementation"(lib("compose-ui-test-junit4"))
    "debugImplementation"(lib("compose-ui-test-manifest"))
}
tasks.withType<Test>().configureEach {
    maxHeapSize = "3g"
    systemProperty("robolectric.graphicsMode", "NATIVE")
    systemProperty("robolectric.pixelCopyRenderMode", "hardware")
    systemProperty("shots", rootProject.file("screenshots").path)
}
