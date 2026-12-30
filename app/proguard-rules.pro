# Shizuku starts this class by name in the shell process.
-keep class app.baricons.shell.ShellService { <init>(...); }
# The framework calls onSampleCollected from native code.
-keepclassmembers class * extends android.view.CompositionSamplingListener { *; }
-dontwarn android.view.CompositionSamplingListener

-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile
