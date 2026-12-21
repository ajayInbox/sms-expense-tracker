# Keep line numbers & source file names in release crash stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# kotlinx.serialization (usually bundled via consumer rules, safe fallback)
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions
-dontnote kotlinx.serialization.AnnotationsKt

# Keep Retrofit / API models & serializers under R8
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-keep @kotlinx.serialization.Serializable class com.tracker.mvp.data.remote.dto.** { *; }
-keepclassmembers class com.tracker.mvp.data.remote.dto.** {
    *** Companion;
}

# RE2J (used by :parser)
-dontwarn com.google.re2j.**