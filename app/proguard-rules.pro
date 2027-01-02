# ProGuard / R8 rules for RC Player

# --- NCNN JNI native bindings ---
-keep class com.rcplayer.app.player.ai.NcnnNative {
    native <methods>;
    *;
}
-keepclasseswithmembernames class * {
    native <methods>;
}

# --- FFmpeg glue: native code calls back into these by name ---
-keep class com.rcplayer.app.player.ffmpeg.** { *; }

# --- SMBJ / DCERPC / BouncyCastle / JSch / Commons-Net ---
-keep class com.hierynomus.** { *; }
-keep class net.engio.mbassy.** { *; }
-keep class com.rapid7.** { *; }
-keep class com.jcraft.jsch.** { *; }
-keep class org.apache.commons.net.** { *; }
-keep class org.bouncycastle.jcajce.** { *; }
-keep class org.bouncycastle.jce.** { *; }
-keep class org.bouncycastle.crypto.** { *; }
-dontwarn com.hierynomus.**
-dontwarn net.engio.mbassy.**
-dontwarn javax.el.**
-dontwarn com.rapid7.**
-dontwarn org.bouncycastle.**
-dontwarn com.jcraft.jsch.**
-dontwarn org.apache.commons.net.**
-dontwarn javax.security.**
-dontwarn javax.naming.**
-dontwarn org.ietf.jgss.**
-dontwarn java.lang.management.**

# --- Media3 ---
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# --- Coil 3 video frame decoder & service loader ---
-keep class coil3.** { *; }
-keep class * implements coil3.util.DecoderServiceLoaderTarget { *; }
-keep class * implements coil3.util.FetcherServiceLoaderTarget { *; }
-dontwarn coil3.**

# --- Coroutines & DataStore ---
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlinx.coroutines.**
