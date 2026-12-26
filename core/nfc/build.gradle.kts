plugins {
    id("tagalong.library")
    id("tagalong.hilt")
}
android { namespace = "com.tagalong.core.nfc" }
dependencies {
    api(project(":core:ndef"))
    api(project(":core:chips"))
}
