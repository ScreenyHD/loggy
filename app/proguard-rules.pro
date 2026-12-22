# R8 / ProGuard rules for Loggy Android App

# Keep Native JNI C++ methods and classes
-keepclasseswithmembernames class * {
    native <methods>;
}

-keep class com.example.loggy.pipeline.NativeMuxer {
    native <methods>;
    *;
}

# Keep Camera2 callbacks and models
-keep class com.example.loggy.camera.** { *; }

# Keep AppSettings and Data models
-keep class com.example.loggy.data.** { *; }

# Keep Jetpack Compose & Kotlin Serialization
-keepclassmembers class * {
    @androidx.compose.runtime.Composable <methods>;
}
