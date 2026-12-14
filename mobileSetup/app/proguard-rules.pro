-keepattributes *Annotation*,InnerClasses,Signature
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.gravity.remote.data.model.** { *; }
-keep,includedescriptorclasses class com.gravity.remote.data.model.**$$serializer { *; }
-keepclassmembers class com.gravity.remote.data.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.gravity.remote.data.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.gravity.remote.update.** { *; }
-keep,includedescriptorclasses class com.gravity.remote.update.**$$serializer { *; }
-keepclassmembers class com.gravity.remote.update.** {
    *** Companion;
}
-keepclasseswithmembers class com.gravity.remote.update.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.gravity.remote.service.ZeroPayloadEnvelope { *; }
-keep,includedescriptorclasses class com.gravity.remote.service.ZeroPayloadEnvelope$$serializer { *; }
-keepclassmembers class com.gravity.remote.service.ZeroPayloadEnvelope {
    *** Companion;
}
-keepclasseswithmembers class com.gravity.remote.service.ZeroPayloadEnvelope {
    kotlinx.serialization.KSerializer serializer(...);
}

-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**

# UniFFI + JNA native bridge (libgravity_tunnel.so)
-keep class com.sun.jna.** { *; }
-keepclassmembers class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class uniffi.** { *; }
-keepclassmembers class uniffi.** { *; }
-keep class com.gravity.remote.tunnel.** { *; }
-dontwarn com.sun.jna.**
-dontwarn java.awt.**
