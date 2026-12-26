# ============================================================================
# File: proguard-rules.pro
# Why it exists: Configures R8 full-mode shrinking, optimization, and safe keep
#                rules for the TV Home (shree.tvhome) release APK/AAB build.
# What it does: Allows R8 to aggressively remove unused Compose, Material, and
#               AndroidX code while keeping essential runtime classes intact.
# ============================================================================

# Keep source line numbers for readable crash stack traces without exposing file names
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Enable extra optimization passes for smaller bytecode and faster TV cold starts
-optimizationpasses 5
-allowaccessmodification

# Remove verbose debug logs in release builds to shrink APK and reduce runtime overhead
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}

# Keep Kotlin coroutines metadata used internally by MainDispatcherFactory
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}

# Keep Jetpack DataStore Preferences wire classes safe under R8 fullMode
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}

# Keep launcher entry Activity referenced directly by AndroidManifest.xml
-keep class com.example.MainActivity { *; }
