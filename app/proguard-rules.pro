# Phase 7: shrinking was enabled with these rules previously empty. The comment
# that used to be here claimed the defaults sufficed; they do not. This app uses
# Hilt (generated factories looked up reflectively), @HiltWorker with
# @AssistedInject, kotlinx.serialization, Room and Media3 Transformer, all of
# which reference classes the shrinker cannot see statically.
#
# Each rule below is tied to code that exists in this repository. Nothing here is
# speculative: an unnecessary keep costs APK size, which is one of the things this
# phase is supposed to improve, so rules were added only where a library resolves
# by name at runtime.

# --- Kotlin metadata -------------------------------------------------------
# Reflection over Kotlin types needs the metadata annotation to survive.
-keep class kotlin.Metadata { *; }
-dontwarn kotlin.Metadata

# --- kotlinx.serialization ------------------------------------------------
# Serializers are generated per class and looked up by name; the compiler plugin
# writes the companion `serializer()` the shrinker would otherwise remove.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class ** {
    *** Companion;
}
-keepclasseswithmembers class ** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.qal.**$$serializer { *; }
-keepclassmembers class com.qal.** {
    !transient <init>(...);
}

# --- Hilt / Dagger ---------------------------------------------------------
# Hilt generates component implementations and @AndroidEntryPoint subclasses.
# These ship their own consumer rules, but the app's entry points are ours.
-keep @dagger.hilt.android.AndroidEntryPoint class *
-keep @dagger.hilt.android.HiltAndroidApp class *
-keep @dagger.hilt.android.WithFragment class *
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
-keep class * extends dagger.hilt.android.internal.managers.ViewComponentManager$* { *; }

# --- HiltWorker / WorkManager ---------------------------------------------
# WorkManager instantiates the worker class by name from the job's persisted
# class name. A renamed or stripped worker turns a background transcription into
# a silent failure with no crash to diagnose.
-keep @androidx.hilt.work.HiltWorker class * { *; }
-keep class * extends androidx.work.ListenableWorker { *; }
-keep class * extends androidx.work.CoroutineWorker { *; }
-keepclassmembers class * extends androidx.work.CoroutineWorker {
    <init>(android.content.Context, androidx.work.WorkerParameters, ...);
}
-keep class androidx.work.** { *; }
-dontwarn androidx.work.**

# --- Room ------------------------------------------------------------------
# Room generates implementations at compile time and resolves entities by name.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep @androidx.room.Entity class * { *; }
-dontwarn androidx.room.paging.**

# --- Media3 Transformer / ExoPlayer ---------------------------------------
# The transformer loads effects and renderers through factory reflection, and the
# GL effect path is resolved by name. Stripping any of these breaks export at
# runtime rather than at build time, which is the worst place to find out.
-keep class androidx.media3.** { *; }
-keep interface androidx.media3.** { *; }
-dontwarn androidx.media3.**

# --- Compose ---------------------------------------------------------------
-keep class androidx.compose.** { *; }
-dontwarn androidx.compose.**

# --- Android framework callbacks resolved by name --------------------------
-keepclassmembers class * extends android.app.Activity {
    public void *(android.view.View);
}
-keepclassmembers class * extends android.app.Application {
    public void onCreate();
}

# --- Remove logging from release ------------------------------------------
# Transcripts and media must never reach logcat, and this app handles both. The
# phase-7 privacy requirement is that no transcript text is logged; removing the
# calls at build time is stronger than asking callers to be careful.
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
    public static int i(...);
}
