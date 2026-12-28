# 骨架阶段无规则；后续模块文档逐条追加（004 将追加 okhttp/serialization 规则）

# kotlinx.serialization（004 §5）
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.tomato.clock.**$$serializer { *; }
-keepclassmembers class com.tomato.clock.** { *** Companion; }
-keepclasseswithmembers class com.tomato.clock.** { kotlinx.serialization.KSerializer serializer(...); }
# okhttp / okio（004 §5）
-dontwarn okhttp3.**
-dontwarn okio.**
