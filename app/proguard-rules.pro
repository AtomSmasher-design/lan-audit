# LAN Audit v4.0.0 MASTER ProGuard / R8 Rules
# Preserves Kotlinx Serialization, Shizuku AIDL IPC, ZXing QR encoding/decoding, and Android components.

# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class com.lanaudit.app.model.**$$serializer { *; }
-keep,includedescriptorclasses class com.lanaudit.app.security.**$$serializer { *; }
-keep,includedescriptorclasses class com.lanaudit.app.export.**$$serializer { *; }
-keepclassmembers class com.lanaudit.app.model.** {
    *** Companion;
}
-keepclassmembers class com.lanaudit.app.security.** {
    *** Companion;
}
-keepclassmembers class com.lanaudit.app.export.** {
    *** Companion;
}
-keepclasseswithmembers class com.lanaudit.app.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class com.lanaudit.app.security.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class com.lanaudit.app.export.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Preserve enum values used by kotlinx.serialization
-keepclassmembers enum com.lanaudit.app.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Shizuku optional privileged IPC & AIDL UserService
-keep class com.lanaudit.app.shizuku.** { *; }
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }

# Keep Android entry points
-keep class com.lanaudit.app.LanAuditApp { *; }
-keep class com.lanaudit.app.MainActivity { *; }
-keep class com.lanaudit.app.monitoring.NetworkMonitorService { *; }

# ZXing pure Java QR library
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**
