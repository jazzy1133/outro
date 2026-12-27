# Outro R8 rules for the manual pipeline (Phase C2).
# Shrinking + optimization ONLY: -dontobfuscate, because this pipeline
# cannot feed R8 the merged AndroidManifest the way AGP does, and name
# stability removes most reflection risk. Library consumer rules from
# each AAR's proguard.txt are added by manual_build.sh on top of these.
-dontobfuscate
-dontpreverify
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations

# --- Framework-named app classes (manifest / meta-data only) ---
# MainActivity + CrashReportActivity are manifest components;
# OutroCastOptionsProvider is named in cast meta-data; the widget
# provider is a manifest receiver. None are reachable from code alone.
-keep class com.opus.music.MainActivity { *; }
-keep class com.opus.music.CrashReportActivity { *; }
-keep class com.opus.music.cast.OutroCastOptionsProvider { *; }
-keep class com.opus.music.widget.** { *; }
-keep class com.opus.music.player.PlayerService { *; }

# --- App singletons & service-locator wiring ---
-keep class com.opus.music.Graph { *; }
-keep class com.opus.music.Session { *; }
-keep class com.opus.music.Graph$** { *; }
-keep class com.opus.music.Session$** { *; }

# --- Player machinery: driven by MediaSession framework callbacks and
# cross-references from the service; keep the whole player + cast stack
# intact (they are small next to the libraries being shrunk). ---
-keep class com.opus.music.player.** { *; }
-keep class com.opus.music.cast.** { *; }
-keep class com.opus.music.party.** { *; }

# --- kotlinx.serialization (canonical rules) ---
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.opus.music.**$$serializer { *; }
-keepclassmembers class com.opus.music.** { *** Companion; }
-keepclasseswithmembers class com.opus.music.** {
    kotlinx.serialization.KSerializer serializer(...);
}
# Model classes are reflected on by the serializer runtime.
-keep @kotlinx.serialization.Serializable class com.opus.music.network.** { *; }
-keep @kotlinx.serialization.Serializable class com.opus.music.data.** { *; }
-keep @kotlinx.serialization.Serializable class com.opus.music.lyrics.** { *; }

# --- Retrofit: the API interface is turned into a runtime proxy ---
-keep interface com.opus.music.network.SubsonicApi { *; }
-keep class retrofit2.** { *; }
-dontwarn retrofit2.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**

# --- Media3 / Cast: their AAR consumer rules do most of the work;
# belt-and-braces for the session + framework surfaces. ---
-keep class androidx.media3.session.** { *; }
-keep class com.google.android.gms.cast.** { *; }
-keep class com.google.android.gms.cast.framework.** { *; }

# --- androidx.startup initializers are named in AAR manifest
# meta-data (invisible to this pipeline): keep the pattern. ---
-keep class * implements androidx.startup.Initializer { *; }
-keep class androidx.startup.** { *; }
-keep class androidx.profileinstaller.** { *; }

# --- NanoHTTPD + ZXing (plain jars, no consumer rules) ---
-keep class fi.iki.elonen.** { *; }
-keep class com.google.zxing.** { *; }

# --- Kotlin / coroutines runtime glue ---
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-dontwarn kotlinx.coroutines.**
-dontwarn org.jetbrains.annotations.**

# --- Coroutines service discovery (canonical consumer rules) ---
# MainDispatcherFactory / CoroutineExceptionHandler providers are found
# via ServiceLoader (META-INF/services) and, on Android, a reflective
# fast path keyed on FastServiceLoaderKt.ANDROID_DETECTED. In the 1.4.0
# build R8 eliminated the sput-boolean that initialises ANDROID_DETECTED
# in <clinit>, leaving it false forever and breaking Dispatchers.Main.
# Keep the flag + getter explicitly; the matching META-INF/services
# merge lives in manual_build.sh Step 7b (both fixes together are the
# 1.4.1 crash fix — see outro/docs/crash-140-investigation.md).
-keepclassmembers class kotlinx.coroutines.internal.FastServiceLoaderKt {
    private static boolean ANDROID_DETECTED;
    public static boolean getANDROID_DETECTED();
}
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory { }
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler { }
-keepclassmembernames class kotlinx.** {
    volatile <fields>;
}

# --- Classes that live in AAR-bundled inner jars (libs/*.jar inside an
# AAR), which this pipeline never feeds to D8 either: referenced by
# appcompat/emoji2 but not part of the shipped dex. Warnings only. ---
-dontwarn androidx.emoji2.**
-dontwarn com.google.flatbuffers.**
