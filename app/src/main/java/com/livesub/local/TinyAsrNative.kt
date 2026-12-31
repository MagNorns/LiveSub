package com.livesub.local

import android.util.Log

/**
 * TinyASR (Apache 2.0, Telegram) 原生 JNI 桥接
 * 纯 CPU 离线语音转文字（单语种 ~30MB，自带 Silero VAD + 标点）
 */
object TinyAsrNative {
    private const val TAG = "TinyAsrNative"

    @Volatile
    var isAvailable: Boolean = false
        private set

    init {
        try {
            System.loadLibrary("tinyasr_jni")
            isAvailable = true
            Log.i(TAG, "libtinyasr_jni.so loaded successfully")
        } catch (t: Throwable) {
            isAvailable = false
            Log.w(TAG, "libtinyasr_jni.so not available: ${t.message}")
        }
    }

    external fun nativeLoad(asrPath: String, vadPath: String): Long
    external fun nativeTranscribe(modelHandle: Long, langCode: String, pcm16k: FloatArray): String
    external fun nativeFree(modelHandle: Long)
}
