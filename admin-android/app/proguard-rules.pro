# Kotlinx Serialization & Retrofit
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.qingyuan.lslife.admin.core.model.**$$serializer { *; }
-keepclassmembers class com.qingyuan.lslife.admin.core.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.qingyuan.lslife.admin.core.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.qingyuan.lslife.admin.core.data.**$$serializer { *; }
-keepclassmembers class com.qingyuan.lslife.admin.core.data.** {
    *** Companion;
}
-keepclasseswithmembers class com.qingyuan.lslife.admin.core.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Retrofit2 & OkHttp3
-keepattributes Signature, Exceptions
-keep class retrofit2.** { *; }
-dontwarn retrofit2.**
-dontwarn okhttp3.**
-dontwarn okio.**
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}

# Biometric & WorkManager
-keep class androidx.biometric.** { *; }
-keep class com.qingyuan.lslife.admin.core.service.** { *; }

# Strip debug logs in release for hardening
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
    public static int i(...);
}
