# ProGuard rules for LiveSub
# Keep OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class okhttp3.** { *; }

# Keep Coroutines
-keepnames class kotlinx.coroutines.** { *; }

# Keep Sherpa-ONNX JNI bindings
-keep class com.k2fsa.sherpa.onnx.** { *; }
