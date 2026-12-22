# OSMDroid keep rules
-keep class org.osmdroid.** { public <fields>; public <methods>; }
-dontwarn org.osmdroid.**

# OkHttp keep rules
-dontwarn okhttp3.**
-dontwarn okio.**

# Security Crypto / Tink compile-only annotations
-dontwarn com.google.errorprone.annotations.**

# Glance keep rules
-keep class * implements androidx.glance.appwidget.action.ActionCallback { public <init>(); }
# Please add these rules to your existing keep rules in order to suppress warnings.
# This is generated automatically by the Android Gradle plugin.
-dontwarn com.google.errorprone.annotations.CanIgnoreReturnValue
-dontwarn com.google.errorprone.annotations.CheckReturnValue
-dontwarn com.google.errorprone.annotations.Immutable
-dontwarn com.google.errorprone.annotations.RestrictedApi
-dontwarn javax.annotation.Nullable
-dontwarn javax.annotation.concurrent.GuardedBy