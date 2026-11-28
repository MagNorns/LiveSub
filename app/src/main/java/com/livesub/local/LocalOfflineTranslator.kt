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
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 端侧免费离线翻译器（基于 Google ML Kit，支持全球 59 种目标语言）
 * 自动检测源语种 -> 按需静默下载 ~30MB 对应语种包 -> 毫秒级离线翻译到目标语言
 */
class LocalOfflineTranslator {

    companion object {
        private const val TAG = "LocalOfflineTranslator"

        /**
         * 在下载本地语音模型或切换目标语言时，提前预下载常用离线翻译语言包（避免进直播间才加载）
         */
        suspend fun preDownloadPacksForTarget(
            targetLangCode: String,
            isEnglishUi: Boolean = false,
            onStatus: ((String) -> Unit)? = null
        ) {
            val targetMlKit = TranslateLanguage.fromLanguageTag(targetLangCode)
                ?: TranslateLanguage.ENGLISH

            // 预置最常见的源语言（英语 + 若目标不是中文则加中文）到目标语言的离线翻译包
            val commonSources = listOf(
                TranslateLanguage.ENGLISH,
                TranslateLanguage.CHINESE
            ).distinct().filter { it != targetMlKit }

            val conditions = DownloadConditions.Builder().build()
            for (src in commonSources) {
                val options = TranslatorOptions.Builder()
                    .setSourceLanguage(src)
                    .setTargetLanguage(targetMlKit)
                    .build()
                val client = Translation.getClient(options)
                try {
                    onStatus?.invoke(
                        if (isEnglishUi) "Pre-loading offline translation ($src→$targetMlKit)..."
                        else "正在预置离线翻译语言包 ($src→$targetMlKit)..."
                    )
                    withTimeout(25000L) {
                        suspendCancellableCoroutine<Unit> { cont ->
                            client.downloadModelIfNeeded(conditions)
                                .addOnSuccessListener { if (cont.isActive) cont.resume(Unit) }
                                .addOnFailureListener { e -> if (cont.isActive) cont.resumeWithException(e) }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "预下载离线翻译包 ($src->$targetMlKit) 跳过: ${e.message}")
                } finally {
                    try {
                        client.close()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private val languageIdentifier = LanguageIdentification.getClient()
    private val translators = ConcurrentHashMap<String, Translator>()
    private val readyPairs = ConcurrentHashMap.newKeySet<String>()

    suspend fun translate(
        text: String,
        targetLangCode: String,
        onStatus: ((String) -> Unit)? = null
    ): Result<String> {
        val cleaned = text.trim()
        if (cleaned.isBlank()) return Result.success("")

        return try {
            val targetMlKit = TranslateLanguage.fromLanguageTag(targetLangCode)
                ?: TranslateLanguage.ENGLISH

            val detectedTag = try {
                withTimeout(3000L) {
                    languageIdentifier.identifyLanguage(cleaned).awaitResult()
                }
            } catch (_: Exception) {
                "und"
            }

            val sourceMlKit = TranslateLanguage.fromLanguageTag(detectedTag)
                ?: if (targetMlKit == TranslateLanguage.ENGLISH) TranslateLanguage.CHINESE else TranslateLanguage.ENGLISH

            // 源语言与目标语言相同，直接返回原文
            if (sourceMlKit == targetMlKit) {
                return Result.success(cleaned)
            }

            val pairKey = "$sourceMlKit->$targetMlKit"
            val translator = translators.getOrPut(pairKey) {
                val options = TranslatorOptions.Builder()
                    .setSourceLanguage(sourceMlKit)
                    .setTargetLanguage(targetMlKit)
                    .build()
                Translation.getClient(options)
            }

            if (!readyPairs.contains(pairKey)) {
                onStatus?.invoke("首次下载离线翻译包(~30MB)...")
                val conditions = DownloadConditions.Builder().build()
                try {
                    withTimeout(18000L) {
                        translator.downloadModelIfNeeded(conditions).awaitResult()
                    }
                    readyPairs.add(pairKey)
                } catch (e: Exception) {
                    Log.w(TAG, "ML Kit 离线翻译包下载超时/失败，回退显示原文: ${e.message}")
                    return Result.success(cleaned)
                }
            }

            val translated = withTimeout(5000L) {
                translator.translate(cleaned).awaitResult().trim()
            }
            Result.success(translated.ifBlank { cleaned })
        } catch (t: Throwable) {
            Log.e(TAG, "本地离线翻译异常: ${t.message}", t)
            Result.success(cleaned)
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
        readyPairs.clear()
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
