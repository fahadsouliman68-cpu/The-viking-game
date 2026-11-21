# قواعد كاملة لتسلسل kotlinx.serialization تحت R8 (حالة التطبيق تُحفظ كـ JSON).
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.theviking.lounge.**$$serializer { *; }
-keepclassmembers class com.theviking.lounge.** { *** Companion; }
-keepclasseswithmembers class com.theviking.lounge.** { kotlinx.serialization.KSerializer serializer(...); }
# نماذج البيانات تُقرأ بالأسماء من ملفات النسخ الاحتياطي
-keep class com.theviking.lounge.** { *; }
