plugins {
    id("tagalong.library")
    id("tagalong.hilt")
}
android { namespace = "dev.xkaper.tagalong.core.nfc" }
dependencies {
    api(project(":core:ndef"))
    api(project(":core:chips"))
}
