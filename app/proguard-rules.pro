# Spotless release rules.
#
# The app is small and reflection-light, but three things must survive shrinking and
# obfuscation: the kotlinx.serialization models persisted by Repo/Downloads, the Media3 session
# service the platform instantiates by name, and the Cast options provider the Cast SDK reads
# from the manifest.

-keepattributes *Annotation*, InnerClasses, Signature, Exceptions

# Persisted and serialized models: field names are the on-disk schema.
-keep class app.spotless.mobile.data.** { *; }
-keepclassmembers class app.spotless.mobile.data.** { *; }
-keep class app.spotless.mobile.cast.** { *; }

# Components the framework and SDKs create themselves from the manifest.
-keep class app.spotless.mobile.MainActivity { *; }
-keep class app.spotless.mobile.SpotlessApplication { *; }
-keep class app.spotless.mobile.playback.PlaybackService { *; }
-keep class * extends androidx.media3.session.MediaSessionService { *; }
-keep class * implements com.google.android.gms.cast.framework.OptionsProvider { *; }
-keep class * extends com.google.android.gms.cast.framework.CastOptionsProvider { *; }

# Cast and Media3 reference optional Play Services classes at compile time only.
-dontwarn com.google.android.gms.**
-dontwarn org.jetbrains.annotations.**
-dontwarn org.conscrypt.**
