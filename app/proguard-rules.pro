# Keep line numbers for readable crash reports, and nothing else.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
# Ktor and coroutines mention optional classes that are not on Android.
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
# A compile-time annotation in Guava, which CameraX brings along.
-dontwarn com.google.j2objc.annotations.**
