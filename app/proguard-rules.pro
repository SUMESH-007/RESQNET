# RESQNET release rules
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.resqnet.**$$serializer { *; }
-keepclassmembers class com.resqnet.** { *** Companion; }
-keepclasseswithmembers class com.resqnet.** { kotlinx.serialization.KSerializer serializer(...); }
-dontwarn org.osmdroid.**
