# ==============================================================================
# JH Music — Production R8 / ProGuard Obfuscation & Shrinking Rules
# ==============================================================================

# Preserve package hierarchy during obfuscation so package-private reflection in
# Media3, NewPipe, Rhino, Moshi, and Compose never breaks in release builds
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve runtime annotations, generic signatures, and Kotlin metadata needed by DI/JSON/Room
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,RuntimeVisibleTypeAnnotations,Signature,InnerClasses,EnclosingMethod,AnnotationDefault
-keep class kotlin.Metadata { *; }

# Strip verbose debug/info logs in release builds so internal traces cannot leak via logcat
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# ==============================================================================
# Kotlinx Serialization (Navigation Compose @Serializable routes & JSON models)
# ==============================================================================
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.**$$serializer { *; }
-keepclassmembers class com.example.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ==============================================================================
# Moshi & Retrofit & OkHttp & Domain / Update / Backup Models
# ==============================================================================
-keepclassmembers class * {
    @com.squareup.moshi.FromJson <methods>;
    @com.squareup.moshi.ToJson <methods>;
}
-keep @com.squareup.moshi.JsonClass class * { *; }
-keep class com.squareup.moshi.kotlin.reflect.** { *; }
-keep class com.example.data.lyrics.** { *; }
-keep class com.example.domain.model.** { *; }
-keep class com.example.data.update.** { *; }
-keep class com.example.data.backup.** { *; }
-keep class com.example.util.CrashLogStore { *; }
-keep class androidx.palette.** { *; }
-dontwarn okio.**
-dontwarn okhttp3.**
-dontwarn retrofit2.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ==============================================================================
# Room Database Entities, DAOs & Generated Implementations
# ==============================================================================
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class com.example.data.local.** { *; }
-keep class com.example.chat.archive.** { *; }

# ==============================================================================
# Firebase Firestore / Auth Data Models (POJO reflection deserialization)
# ==============================================================================
-keep class com.example.data.cloud.** { *; }
-keep class com.example.chat.** { *; }
-keep class com.example.jam.** { *; }
-keepclassmembers class com.example.data.cloud.** {
    public <init>(...);
    public <fields>;
    public <methods>;
}
-keepclassmembers class com.example.chat.** {
    public <init>(...);
    public <fields>;
    public <methods>;
}
-keepclassmembers class com.example.jam.** {
    public <init>(...);
    public <fields>;
    public <methods>;
}
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**

# ==============================================================================
# Dagger / Hilt Dependency Injection
# ==============================================================================
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
-keep class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}

# ==============================================================================
# Media3 / ExoPlayer & Home Screen AppWidgetProvider
# ==============================================================================
-keep class androidx.media3.** { *; }
-keep class com.example.player.JHMusicPlaybackService { *; }
-keep class com.example.player.JHMusicDownloadService { *; }
-keep class com.example.widget.JHMusicWidgetProvider { *; }
-keep class com.example.commute.CommuteAlarmService { *; }
-dontwarn androidx.media3.**

# ==============================================================================
# NewPipe Extractor & Mozilla Rhino JS Engine (YouTube Stream Signature Solving)
# ==============================================================================
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.** { *; }
-keep class com.grack.nanojson.** { *; }
-keep class org.jsoup.** { *; }
-dontwarn org.schabi.newpipe.extractor.**
-dontwarn org.mozilla.javascript.**
-dontwarn org.jsoup.**
-dontwarn com.grack.nanojson.**

# ==============================================================================
# AndroidX Security Crypto (Tink / EncryptedSharedPreferences / Ed25519) & Biometric
# ==============================================================================
-keep class androidx.security.crypto.** { *; }
-keep class com.google.crypto.tink.** { *; }
-keep class com.google.crypto.tink.subtle.Ed25519Verify { *; }
-keep class com.google.crypto.tink.subtle.Ed25519 { *; }
-keep class com.google.crypto.tink.subtle.Ed25519Constants { *; }
-keep class com.google.crypto.tink.subtle.Field25519 { *; }
-dontwarn com.google.crypto.tink.**
-keep class androidx.biometric.** { *; }
-keep class androidx.credentials.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }

# ==============================================================================
# Firebase App Check, reCAPTCHA Enterprise & Firebase AI Logic (Gemini)
# ==============================================================================
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.google.firebase.appcheck.** { *; }
-keep class com.google.android.recaptcha.** { *; }
-keep class com.google.android.play.core.integrity.** { *; }
-keep class com.google.firebase.ai.** { *; }
-dontwarn com.google.android.recaptcha.**
-dontwarn com.google.firebase.appcheck.**
-dontwarn com.google.android.play.core.integrity.**
-dontwarn com.google.firebase.ai.**

