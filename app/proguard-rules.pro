-dontobfuscate
-dontwarn **
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

-keep class com.moviznow.app.data.** { *; }
-keep class com.google.firebase.** { *; }
-keep class kotlinx.serialization.** { *; }
-keep class androidx.media3.cast.** { *; }
-keep class androidx.mediarouter.** { *; }
-keep class com.google.android.gms.cast.** { *; }

