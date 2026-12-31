# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses, EnclosingMethod, Signature, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,allowobfuscation,allowshrinking interface kotlinx.serialization.KSerializer
-keep class com.calendarsync.app.data.remote.google.dto.** { *; }
-keepclassmembers class com.calendarsync.app.data.remote.google.dto.** { *; }

# Retrofit
-keep,allowobfuscation,allowshrinking interface com.calendarsync.app.data.remote.google.GoogleCalendarApi { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn retrofit2.**

# AppAuth
-keep class net.openid.appauth.** { *; }
