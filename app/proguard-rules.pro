# CinePro Cam Release / AAB ProGuard Rules

# Preserve ML Kit on-device Selfie Segmentation models & JNI entry points
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_segmentation_bundled.** { *; }
-keep class com.google.android.libraries.vision.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**

# Preserve Camera2 & MediaCodec JNI callbacks
-keep class android.hardware.camera2.** { *; }
-keep class android.media.** { *; }
-keep class com.cinepro.cam.camera.** { *; }
-keep class com.cinepro.cam.gl.** { *; }
-keep class com.cinepro.cam.audio.** { *; }
-keep class com.cinepro.cam.recorder.** { *; }

# Keep Kotlin Coroutines & Compose metadata
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes *Annotation*
