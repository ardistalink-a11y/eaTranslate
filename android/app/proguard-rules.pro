# Keep ML Kit and OkHttp classes intact if minification is enabled later
-keep class com.google.mlkit.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
