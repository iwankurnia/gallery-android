# Gallery's R8 rules. Libraries ship their own consumer rules (Media3, Coil, Compose, DataStore,
# kotlinx-serialization); these cover what the app itself relies on.

# Navigation routes and stored JSON (albums, captions, vault index, edit states) use
# kotlinx.serialization: keep the generated serializers of our @Serializable classes.
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-keepclassmembers @kotlinx.serialization.Serializable class com.iwankurnia.gallery.** {
    *** Companion;
    static <fields>;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class com.iwankurnia.gallery.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.iwankurnia.gallery.**$$serializer { *; }
-keepclassmembers enum com.iwankurnia.gallery.** { *; }

# osmdroid builds its tile sources and caches partly by reflection.
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**

# Crash reports stay readable without shipping a mapping file.
-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile
