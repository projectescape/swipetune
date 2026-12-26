# Rust looks up JNI names directly. TagLib returns Kotlin objects from C++.
-keep class dev.swipetune.app.AudioPrint { *; }
-keep class com.kyant.taglib.** { *; }
# Media3 discovers the optional FFmpeg extension by class name.
-keep class androidx.media3.decoder.ffmpeg.** { *; }
