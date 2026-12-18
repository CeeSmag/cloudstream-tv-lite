# CloudStream TV Lite: R8 shrinking without renaming (TASKS.md F8, F105).
#
# Plugins (.cs3) are separate dex files loaded at runtime. They call into the app and its libraries
# by name, so nothing they can reach may be renamed or removed. R8 only drops code that nothing,
# including plugins, can reach. After changing these rules, run the plugin API check (dexapi.py)
# against the release APK.

-dontobfuscate
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions,SourceFile,LineNumberTable,RuntimeVisible*Annotations,AnnotationDefault,KotlinMetadata

# The app and the plugin API (library, shared, nicehttp, ...)
-keep class com.lagradost.** { *; }
-keep interface com.lagradost.** { *; }

# Libraries plugins use directly (found with pluginpkgs.py on the 93 kept Phisher plugins)
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keep class kotlinx.serialization.** { *; }
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-keep class org.jsoup.** { *; }
-keep class com.fleeksoft.ksoup.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keep class com.google.gson.** { *; }
-keep class io.ktor.** { *; }
-keep class org.jetbrains.annotations.** { *; }
-keep class androidx.annotation.** { *; }
-keep class androidx.compose.** { *; }
-keep class androidx.activity.** { *; }
-keep class androidx.appcompat.** { *; }
-keep class androidx.core.** { *; }
-keep class androidx.fragment.** { *; }
-keep class androidx.lifecycle.** { *; }
-keep class com.google.android.material.** { *; }

# Loaded by reflection inside the app or its libraries
-keep class androidx.media3.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.** { *; }
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.conscrypt.** { *; }

# Release builds drop verbose/debug/info logging from the app's own code
# (com.lagradost.api.Log, the plugin logging API, is not touched)
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Desktop-Java classes referenced by Rhino, Jackson and Ktor code paths that never run on Android
-dontwarn java.beans.**
-dontwarn java.lang.management.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
