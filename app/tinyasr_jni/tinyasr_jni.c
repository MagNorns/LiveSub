#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <android/log.h>
#include "tinyasr.h"

#define LOG_TAG "TinyAsrJNI"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

JNIEXPORT jlong JNICALL
Java_com_livesub_local_TinyAsrNative_nativeLoad(
    JNIEnv *env,
    jobject thiz,
    jstring jAsrPath,
    jstring jVadPath
) {
    (void)thiz;
    if (!jAsrPath || !jVadPath) return 0;

    const char *asrPath = (*env)->GetStringUTFChars(env, jAsrPath, NULL);
    const char *vadPath = (*env)->GetStringUTFChars(env, jVadPath, NULL);
    if (!asrPath || !vadPath) {
        if (asrPath) (*env)->ReleaseStringUTFChars(env, jAsrPath, asrPath);
        if (vadPath) (*env)->ReleaseStringUTFChars(env, jVadPath, vadPath);
        return 0;
    }

    char err[512] = {0};
    tinyasr_models *m = tinyasr_load_file(asrPath, vadPath, err, sizeof(err));
    (*env)->ReleaseStringUTFChars(env, jAsrPath, asrPath);
    (*env)->ReleaseStringUTFChars(env, jVadPath, vadPath);

    if (!m) {
        LOGE("tinyasr_load_file failed: %s", err);
        return 0;
    }
    tinyasr_set_threads(m, 2);
    LOGI("tinyasr_load_file succeeded (api v%u)", tinyasr_version());
    return (jlong)(intptr_t)m;
}

JNIEXPORT jstring JNICALL
Java_com_livesub_local_TinyAsrNative_nativeTranscribe(
    JNIEnv *env,
    jobject thiz,
    jlong modelHandle,
    jstring jLang,
    jfloatArray jPcm
) {
    (void)thiz;
    if (modelHandle == 0 || !jLang || !jPcm) {
        return (*env)->NewStringUTF(env, "");
    }

    tinyasr_models *m = (tinyasr_models *)(intptr_t)modelHandle;
    const char *lang = (*env)->GetStringUTFChars(env, jLang, NULL);
    if (!lang) return (*env)->NewStringUTF(env, "");

    char err[512] = {0};
    tinyasr_file *f = tinyasr_file_new(m, lang, 1, err, sizeof(err));
    (*env)->ReleaseStringUTFChars(env, jLang, lang);
    if (!f) {
        LOGE("tinyasr_file_new failed: %s", err);
        return (*env)->NewStringUTF(env, "");
    }

    jsize len = (*env)->GetArrayLength(env, jPcm);
    jfloat *pcm = (*env)->GetFloatArrayElements(env, jPcm, NULL);
    if (pcm && len > 0) {
        tinyasr_file_push(f, (const float *)pcm, (size_t)len);
    }
    if (pcm) {
        (*env)->ReleaseFloatArrayElements(env, jPcm, pcm, JNI_ABORT);
    }

    tinyasr_file_finish(f);

    size_t cap = 4096;
    size_t used = 0;
    char *out = (char *)malloc(cap);
    if (!out) {
        tinyasr_file_free(f);
        return (*env)->NewStringUTF(env, "");
    }
    out[0] = '\0';

    const char *piece = NULL;
    while ((piece = tinyasr_file_next(f)) != NULL) {
        size_t plen = strlen(piece);
        if (used + plen + 2 >= cap) {
            cap = (used + plen + 2) * 2;
            char *next = (char *)realloc(out, cap);
            if (!next) break;
            out = next;
        }
        memcpy(out + used, piece, plen);
        used += plen;
        out[used++] = '\n';
        out[used] = '\0';
    }

    tinyasr_file_free(f);
    jstring result = (*env)->NewStringUTF(env, out);
    free(out);
    return result;
}

JNIEXPORT void JNICALL
Java_com_livesub_local_TinyAsrNative_nativeFree(
    JNIEnv *env,
    jobject thiz,
    jlong modelHandle
) {
    (void)env;
    (void)thiz;
    if (modelHandle != 0) {
        tinyasr_models *m = (tinyasr_models *)(intptr_t)modelHandle;
        tinyasr_free(m);
    }
}
