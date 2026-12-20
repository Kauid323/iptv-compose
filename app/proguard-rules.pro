# ---- R8 配置（release）----
# kotlinx.serialization：保留 @Serializable 类的序列化器和 Companion，避免运行时找不到 serializer。
-keepattributes *Annotation*,InnerClasses,Signature,Exceptions,EnclosingMethod
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault

-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}

-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclassmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}

-if @kotlinx.serialization.Serializable class ** {
    public static ** INSTANCE;
}
-keepclassmembers class <1> {
    public static <1> INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}

-dontnote kotlinx.serialization.AnnotationsKt

# OkHttp / Conscrypt 等可选依赖
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ijkplayer：libijkplayer.so 按固定类名/方法名通过 JNI 回调 Java，整个播放器包必须保留
-keep class tv.danmaku.ijk.media.player.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
-dontwarn tv.danmaku.ijk.media.player.**
