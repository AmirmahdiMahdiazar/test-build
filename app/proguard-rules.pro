-keepattributes *Annotation*, Signature
-keepclassmembers class com.relaysms.app.data.model.** { *; }
-keep,allowobfuscation,allowshrinking class kotlinx.serialization.internal.** { *; }
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-keep class androidx.work.** { *; }
