# قواعد تسلسل kotlinx.serialization تحت R8 (حالة التطبيق تُحفظ كـ JSON).
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.theviking.lounge.**$$serializer { *; }
-keepclassmembers class com.theviking.lounge.** { *** Companion; }
-keepclasseswithmembers class com.theviking.lounge.** { kotlinx.serialization.KSerializer serializer(...); }
# الحقول تُقرأ بأسمائها من ملفات النسخ الاحتياطي، فنُبقي أعضاء النماذج المسلسلة فقط (لا كل الكود)
-keepclassmembers @kotlinx.serialization.Serializable class com.theviking.lounge.** { *; }
-keep,includedescriptorclasses class com.theviking.shared.**$$serializer { *; }
-keepclassmembers class com.theviking.shared.** { *** Companion; }
-keepclasseswithmembers class com.theviking.shared.** { kotlinx.serialization.KSerializer serializer(...); }
