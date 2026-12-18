# R8 / ProGuard rules for release builds.
# (minifyEnabled is false for now; these are ready for when it is turned on.)

# Gson uses reflection on the classes it (de)serializes.
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.jarvis.assistant.ai.** { *; }
-dontwarn okhttp3.**
-dontwarn retrofit2.**
