# Keep Kotlin metadata and Compose/Service classes intact
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}
