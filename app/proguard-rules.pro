# Haolei release rules (R8). Room, Hilt/Dagger, Retrofit, OkHttp, WorkManager and Glance ship their own consumer rules;
# only what this app adds on top of them is listed here.

# Readable crash reports: keep file names and line numbers; the Play Console de-obfuscates them with mapping.txt.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Exception class names end up in messages shown to the user and in logs ("SocketTimeoutException", ...).
-keepnames class * extends java.lang.Throwable

# kotlinx.serialization (the officially recommended rules): serializers of our @Serializable DTOs and backup
# classes are found through their Companion objects.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class org.marareih.haolei.**$$serializer { *; }
-keepclassmembers class org.marareih.haolei.** { *** Companion; }
-keepclasseswithmembers class org.marareih.haolei.** { kotlinx.serialization.KSerializer serializer(...); }
