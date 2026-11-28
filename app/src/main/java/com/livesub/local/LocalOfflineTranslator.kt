package com.livesub.local

import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 端侧免费离线翻译器（基于 Google ML Kit）
 * 自动检测语种 -> 首次按需静默下载 ~30MB 对应语种包 -> 毫秒级离线翻译为简体中文
 */
class LocalOfflineTranslator {

    companion object {
        private const val TAG = "LocalOfflineTranslator"
    }

    private val languageIdentifier = LanguageIdentification.getClient()
    private val translators = ConcurrentHashMap<String, Translator>()
    private val readyLanguages = ConcurrentHashMap.newKeySet<String>()

    suspend fun translateToChinese(text: String): Result<String> {
        val cleaned = text.trim()
        if (cleaned.isBlank()) return Result.success("")

        return try {
            val detectedTag = try {
                languageIdentifier.identifyLanguage(cleaned).awaitResult()
            } catch (_: Exception) {
                "und"
            }

            // 已是中文直接返回，避免无意义翻译
            if (detectedTag.startsWith("zh")) {
                return Result.success(cleaned)
            }

            val mlKitLang = TranslateLanguage.fromLanguageTag(detectedTag)
                ?: TranslateLanguage.ENGLISH

            if (mlKitLang == TranslateLanguage.CHINESE) {
                return Result.success(cleaned)
            }

            val translator = translators.getOrPut(mlKitLang) {
                val options = TranslatorOptions.Builder()
                    .setSourceLanguage(mlKitLang)
                    .setTargetLanguage(TranslateLanguage.CHINESE)
                    .build()
                Translation.getClient(options)
            }

            if (!readyLanguages.contains(mlKitLang)) {
                val conditions = DownloadConditions.Builder().build()
                translator.downloadModelIfNeeded(conditions).awaitResult()
                readyLanguages.add(mlKitLang)
            }

            val translated = translator.translate(cleaned).awaitResult().trim()
            Result.success(translated.ifBlank { cleaned })
        } catch (e: Exception) {
            Log.e(TAG, "本地离线翻译异常: ${e.message}", e)
            Result.failure(e)
        }
    }

    fun close() {
        try {
            languageIdentifier.close()
        } catch (_: Exception) {
        }
        translators.values.forEach {
            try {
                it.close()
            } catch (_: Exception) {
            }
        }
        translators.clear()
        readyLanguages.clear()
    }

    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { e ->
            if (cont.isActive) cont.resumeWithException(e)
        }
    }
}
