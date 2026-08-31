# Add project specific ProGuard rules here.
-keepattributes SourceFile,LineNumberTable

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# App @Serializable DTOs and models
-keep,includedescriptorclasses class com.gosplan.valenmetro.network.dto.** { *; }
-keep,includedescriptorclasses class com.gosplan.valenmetro.model.** { *; }

# slf4j: Ktor/OkHttp reference StaticLoggerBinder, which is absent on Android.
# Without this binding slf4j falls back to a NOP logger; R8 flags the missing
# class unless warned off.
-dontwarn org.slf4j.impl.StaticLoggerBinder
