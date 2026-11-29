# Keep line numbers & source file names in release crash stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# kotlinx.serialization (usually bundled via consumer rules, safe fallback)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

# Keep Retrofit / API models if minification is enabled later
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}

# RE2J (used by :parser)
-dontwarn com.google.re2j.**