# Preserve Kotlinx Serialization DTOs and Retrofit service interfaces under R8
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class com.fourteenzones.serveeasy.core.data.remote.dto.** {
    *;
}
-keep,includedescriptorclasses class com.fourteenzones.serveeasy.core.data.remote.dto.**$$serializer { *; }
-keepclassmembers class com.fourteenzones.serveeasy.core.data.remote.dto.**$Companion {
    *** serializer();
}
