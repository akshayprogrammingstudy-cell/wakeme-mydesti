# Keep Room/local data models
-keep class com.wakeme.app.data.local.** { *; }

# Keep osmdroid classes used via reflection
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**
