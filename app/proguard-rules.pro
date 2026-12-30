# Shizuku and our direct shell launcher start these classes by name in the shell process.
-keep class app.baricons.shell.ShellService { <init>(...); }
-keepclassmembers class app.baricons.shell.ShellService { android.os.IBinder client; }
-keep class app.baricons.shell.ShellMain { public static void main(java.lang.String[]); }
# The framework calls onSampleCollected from native code.
-keepclassmembers class * extends android.view.CompositionSamplingListener { *; }
-dontwarn android.view.CompositionSamplingListener
# Conscrypt & libadb JNI/reflection
-keep class org.conscrypt.** { *; }
-dontwarn org.conscrypt.**
-keep class io.github.muntashirakon.crypto.spake2.** { *; }
-dontwarn io.github.muntashirakon.**
-dontwarn org.bouncycastle.**

-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile
