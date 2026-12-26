# ============================================================================
# File: proguard-rules.pro
# Why it exists: Configures R8 full-mode shrinking, optimization, and safe keep
#                rules for the TV Home (shree.tvhome) release APK/AAB build.
# What it does: Aggressively removes unused Compose, Material, and AndroidX
#               bytecode while keeping essential runtime entry points intact.
# ============================================================================

# Keep source line numbers for readable crash stack traces without exposing file names
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Enable aggressive bytecode optimization passes for smaller APK and faster TV startup
-optimizationpasses 5
-allowaccessmodification

# Strip verbose and debug Log calls from release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}

# Keep launcher entry Activity and TvRemoteBridge public API
-keep class com.example.MainActivity { *; }
-keep class com.example.TvRemoteBridge { *; }
-keep class com.example.TvRemoteBridge$PairingInfo { *; }
