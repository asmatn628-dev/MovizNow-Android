# Enable R8 shrinking & obfuscation (removed -dontobfuscate for Google Play DEX optimization compliance)
-repackageclasses 'o'
-allowaccessmodification

# Preserve attributes needed for Play Console stack traces (bundled mapping.txt) and annotations
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# Keep @JavascriptInterface methods for WebView JS bridges (e.g. YouTubePlayerBridge)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep kotlinx.serialization generated serializers & Companion objects for data models
-dontnote kotlinx.serialization.SerializationKt
-keep,includedescriptorclasses class com.moviznow.app.data.model.**$$serializer { *; }
-keepclassmembers class com.moviznow.app.data.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.moviznow.app.data.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Media3 CastOptionsProvider referenced by string name in AndroidManifest.xml
-keep class androidx.media3.cast.DefaultCastOptionsProvider { *; }

# Keep Google Play Billing client classes
-keep class com.android.billingclient.** { *; }

# Suppress non-fatal third-party optional dependency warnings
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
