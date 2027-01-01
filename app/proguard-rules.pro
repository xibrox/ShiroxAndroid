# Crash reports stay readable; the names cost little.
-dontobfuscate

# JNA and the generated bindings find each other by name, from both sides.
-keep class com.sun.jna.** { *; }
-keep class dev.shirox.core.** { *; }
-dontwarn java.awt.**

# libass calls back into its own classes.
-keep class io.github.peerless2012.** { *; }

# What modules' pages call.
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
