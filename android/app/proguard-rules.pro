# Preserve rustls-platform-verifier Android TrustManager JNI classes
-keep, includedescriptorclasses class org.rustls.platformverifier.** { *; }

# Preserve JNA & UniFFI native bindings
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.Library { *; }
-keep class * implements com.sun.jna.Callback { *; }
-keep class * extends com.sun.jna.Structure { *; }
-keepclassmembers class * implements com.sun.jna.Callback { *; }
-keepclassmembers class * extends com.sun.jna.Structure { *; }
-keep class uniffi.velox_app_ffi.** { *; }
-keep interface uniffi.velox_app_ffi.** { *; }
-keepclassmembers class uniffi.velox_app_ffi.** { *; }
-keep class tm.veloxpass.app.VeloxApplication { *; }
-keep class tm.veloxpass.app.MainActivity { *; }
-keep class tm.veloxpass.app.CrashReportActivity { *; }
-keep class tm.veloxpass.feature.checkout.AcsFallbackWebViewActivity { *; }

# Preserve Kotlin Serialization DTOs & Vault models
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keepclassmembers class tm.veloxpass.** { @kotlinx.serialization.Serializable <fields>; }
-keepclassmembers class tm.veloxpass.core.model.** { *; }
-keep class tm.veloxpass.core.model.**$Companion { *; }
-keep class tm.veloxpass.core.model.**$$serializer { *; }
-dontnote kotlinx.serialization.**

# Ignore compile-time-only annotations (Tink / Guava) & desktop AWT refs inside JNA
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn com.sun.jna.**
-dontwarn java.awt.**
