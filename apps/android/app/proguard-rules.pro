# Release shrinking rules. Libraries ship their own consumer rules; only
# app-specific additions belong here.

# kotlinx.serialization: keep generated serializers for @Serializable classes.
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class **$$serializer { *; }
-keepclasseswithmembers class app.scanova.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# OpenCV and SQLCipher call back into Java from native code.
-keep class org.opencv.** { *; }
-keep class net.zetetic.database.** { *; }

# ML Kit (text recognition, QR codes) creates these classes by name. Its own rule
# keeps the classes only: since AGP 9 a rule must name the constructor to keep it,
# and without one recognition fails on every page, with nothing but a line in the log.
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    <init>();
}
