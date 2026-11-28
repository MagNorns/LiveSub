package com.livesub.local

import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 零门槛免费翻译引擎（兼容海外机型与国行小米/华为/OV 等无 GMS 或分应用代理环境）
 *
 * 三级无感加速策略（绝不阻塞直播浮窗）：
 * 1. 若本机已有 ML Kit 离线语言包 -> 纯端侧离线毫秒级翻译（飞行模式可用）
 * 2. 若国行系统拦截了系统级词库包下载 -> 自动走 App 自身网络栈极速免 Key 翻译（GTX / 有道直连 / MyMemory 多路兜底），同时后台静默尝试缓存离线包，0 秒等待直接出译文！
 */
class LocalOfflineTranslator {

    companion object {
        private const val TAG = "LocalOfflineTranslator"
        private val bgScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        private val attemptedBgDownloads = ConcurrentHashMap.newKeySet<String>()

        /**
         * 下载本地语音模型时顺带尝试预热离线词库（短超时 5 秒，国行受限环境快速跳过不卡进度条）
         */
        suspend fun preDownloadPacksForTarget(
            targetLangCode: String,
            isEnglishUi: Boolean = false,
            onStatus: ((String) -> Unit)? = null
        ) {
            val targetMlKit = TranslateLanguage.fromLanguageTag(targetLangCode)
                ?: TranslateLanguage.ENGLISH

            val modelsToWarm = listOf(
                TranslateLanguage.CHINESE,
                targetMlKit
            ).distinct().filter { it != TranslateLanguage.ENGLISH }

            val manager = RemoteModelManager.getInstance()
            val conditions = DownloadConditions.Builder().build()

            for (lang in modelsToWarm) {
                try {
                    val model = TranslateRemoteModel.Builder(lang).build()
                    val already = withTimeout(1500L) {
                        suspendCancellableCoroutine<Boolean> { cont ->
                            manager.isModelDownloaded(model)
                                .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                                .addOnFailureListener { if (cont.isActive) cont.resume(false) }
                        }
                    }
                    if (already) continue

                    onStatus?.invoke(
                        if (isEnglishUi) "Checking offline pack ($lang)..."
                        else "正在检查离线语言包 ($lang)..."
                    )
                    withTimeout(5000L) {
                        suspendCancellableCoroutine<Unit> { cont ->
                            manager.download(model, conditions)
                                .addOnSuccessListener { if (cont.isActive) cont.resume(Unit) }
                                .addOnFailureListener { e -> if (cont.isActive) cont.resumeWithException(e) }
                        }
                    }
                } catch (e: Exception) {
                    Log.i(TAG, "系统级离线词库 ($lang) 受限跳过，运行时将自动启用内置免Key极速翻译通道: ${e.message}")
                }
            }
        }
    }

    private val languageIdentifier = LanguageIdentification.getClient()
    private val translators = ConcurrentHashMap<String, Translator>()
    private val confirmedOfflineLangs = ConcurrentHashMap.newKeySet<String>().apply {
        add(TranslateLanguage.ENGLISH)
    }

    private val fastHttpClient = OkHttpClient.Builder()
        .connectTimeout(2200, TimeUnit.MILLISECONDS)
        .readTimeout(3200, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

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

            val sourceMlKit = detectSourceLanguage(cleaned, targetMlKit)

            // 源语言与目标语言相同，直接返回原文
            if (sourceMlKit == targetMlKit) {
                return Result.success(cleaned)
            }

            // 1. 检查端侧离线包是否已就绪（毫秒级本地磁盘检查，绝不在直播中卡死等待 30MB 下载！）
            if (isOfflinePairReady(sourceMlKit, targetMlKit)) {
                val pairKey = "$sourceMlKit->$targetMlKit"
                val translator = translators.getOrPut(pairKey) {
                    val options = TranslatorOptions.Builder()
                        .setSourceLanguage(sourceMlKit)
                        .setTargetLanguage(targetMlKit)
                        .build()
                    Translation.getClient(options)
                }
                val offlineRes = try {
                    withTimeout(2500L) {
                        translator.translate(cleaned).awaitResult().trim()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "端侧离线翻译异常，切换免Key极速通道: ${e.message}")
                    ""
                }
                if (offlineRes.isNotBlank() && offlineRes != cleaned) {
                    return Result.success(offlineRes)
                }
            } else {
                // 后台静默非阻塞尝试一次下载（不卡当前字幕）
                triggerSilentBackgroundDownloadOnce(sourceMlKit)
                triggerSilentBackgroundDownloadOnce(targetMlKit)
            }

            // 2. 走 App 自身 OkHttpClient 免 Key 极速翻译（兼容国行小米/华为分应用代理与国内直连网络）
            onStatus?.invoke("翻译中...")
            val fastTranslated = translateViaZeroKeyHttp(cleaned, sourceMlKit, targetLangCode)
            Result.success(fastTranslated.ifBlank { cleaned })
        } catch (t: Throwable) {
            Log.e(TAG, "免费翻译异常: ${t.message}", t)
            Result.success(cleaned)
        }
    }

    private suspend fun detectSourceLanguage(text: String, targetMlKit: String): String {
        // 先用 0ms Unicode 字符集快速判定中日韩俄，零 GMS 依赖且短句更稳
        var cjkCount = 0
        var kanaCount = 0
        var hangulCount = 0
        var cyrillicCount = 0
        var latinCount = 0
        for (ch in text) {
            when (ch.code) {
                in 0x3040..0x30FF -> kanaCount++
                in 0xAC00..0xD7AF, in 0x1100..0x11FF -> hangulCount++
                in 0x4E00..0x9FFF -> cjkCount++
                in 0x0400..0x04FF -> cyrillicCount++
                in 0x0041..0x005A, in 0x0061..0x007A -> latinCount++
            }
        }
        if (kanaCount > 0) return TranslateLanguage.JAPANESE
        if (hangulCount > 0) return TranslateLanguage.KOREAN
        if (cjkCount >= 2 && cjkCount >= latinCount) return TranslateLanguage.CHINESE
        if (cyrillicCount >= 2) return TranslateLanguage.RUSSIAN

        val detectedTag = try {
            withTimeout(1200L) {
                languageIdentifier.identifyLanguage(text).awaitResult()
            }
        } catch (_: Exception) {
            "und"
        }

        return TranslateLanguage.fromLanguageTag(detectedTag)
            ?: if (targetMlKit == TranslateLanguage.ENGLISH) TranslateLanguage.CHINESE else TranslateLanguage.ENGLISH
    }

    private suspend fun isOfflinePairReady(src: String, dst: String): Boolean {
        return isSingleModelOnDisk(src) && isSingleModelOnDisk(dst)
    }

    private suspend fun isSingleModelOnDisk(lang: String): Boolean {
        if (confirmedOfflineLangs.contains(lang)) return true
        return try {
            val model = TranslateRemoteModel.Builder(lang).build()
            val exists = withTimeout(1000L) {
                RemoteModelManager.getInstance().isModelDownloaded(model).awaitResult()
            }
            if (exists) {
                confirmedOfflineLangs.add(lang)
            }
            exists
        } catch (_: Exception) {
            false
        }
    }

    private fun triggerSilentBackgroundDownloadOnce(lang: String) {
        if (lang == TranslateLanguage.ENGLISH || confirmedOfflineLangs.contains(lang)) return
        if (!attemptedBgDownloads.add(lang)) return

        bgScope.launch {
            try {
                val model = TranslateRemoteModel.Builder(lang).build()
                val conditions = DownloadConditions.Builder().build()
                withTimeout(30000L) {
                    suspendCancellableCoroutine<Unit> { cont ->
                        RemoteModelManager.getInstance().download(model, conditions)
                            .addOnSuccessListener {
                                confirmedOfflineLangs.add(lang)
                                if (cont.isActive) cont.resume(Unit)
                            }
                            .addOnFailureListener { e ->
                                if (cont.isActive) cont.resumeWithException(e)
                            }
                    }
                }
            } catch (_: Exception) {
                // 国行系统无 GMS 或被拦截时静默忽略，不打扰用户
            }
        }
    }

    /**
     * 三路免 Key 极速 HTTP 翻译兜底（走 App 进程 OkHttpClient，无视国行系统下载器限制）：
     * 路线 A: Google GTX 极速接口（看 YouTube/X/TikTok 开代理时 ~150ms 毫秒级响应，支持全部 59 种语言）
     * 路线 B: 有道轻接口（国内 5G/Wi-Fi 纯直连无代理环境下 ~120ms 毫秒级英日韩法俄 -> 中文互译）
     * 路线 C: MyMemory 全球直连公共接口（国内直连支持全语种互译兜底）
     */
    private suspend fun translateViaZeroKeyHttp(
        text: String,
        sourceLang: String,
        targetLang: String
    ): String = withContext(Dispatchers.IO) {
        val normTarget = normalizeLangTag(targetLang)
        val encodedText = URLEncoder.encode(text, "UTF-8")

        // 路线 A: Google GTX（走 App 自有网络栈，支持分应用 VPN）
        try {
            val gtxUrl = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$normTarget&dt=t&q=$encodedText"
            val req = Request.Builder()
                .url(gtxUrl)
                .header("User-Agent", "Mozilla/5.0")
                .build()
            fastHttpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val sentences = JSONArray(body).optJSONArray(0)
                    if (sentences != null && sentences.length() > 0) {
                        val sb = StringBuilder()
                        for (i in 0 until sentences.length()) {
                            val seg = sentences.optJSONArray(i)?.optString(0).orEmpty()
                            sb.append(seg)
                        }
                        val out = sb.toString().trim()
                        if (out.isNotBlank()) return@withContext out
                    }
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "GTX 通道不可达，切换国内直连通道: ${e.message}")
        }

        // 路线 B: 国内无代理直连极速通道（中文目标或中英互译优先走有道 JSON 轻接口）
        if (normTarget.startsWith("zh") || (sourceLang == "zh" && normTarget == "en")) {
            try {
                val ydUrl = "https://fanyi.youdao.com/translate?&doctype=json&type=AUTO&i=$encodedText"
                val req = Request.Builder()
                    .url(ydUrl)
                    .header("User-Agent", "Mozilla/5.0")
                    .build()
                fastHttpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val root = JSONObject(resp.body?.string().orEmpty())
                        if (root.optInt("errorCode", -1) == 0) {
                            val outer = root.optJSONArray("translateResult")
                            if (outer != null) {
                                val sb = StringBuilder()
                                for (i in 0 until outer.length()) {
                                    val inner = outer.optJSONArray(i) ?: continue
                                    for (j in 0 until inner.length()) {
                                        sb.append(inner.optJSONObject(j)?.optString("tgt").orEmpty())
                                    }
                                }
                                val out = sb.toString().trim()
                                if (out.isNotBlank()) return@withContext out
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "有道直连通道异常: ${e.message}")
            }
        }

        // 路线 C: MyMemory 全球免 Key 直连公共 API（覆盖全部 59 语种）
        try {
            val srcTag = normalizeLangTag(sourceLang)
            val pair = URLEncoder.encode("$srcTag|$normTarget", "UTF-8")
            val mmUrl = "https://api.mymemory.translated.net/get?q=$encodedText&langpair=$pair"
            val req = Request.Builder()
                .url(mmUrl)
                .header("User-Agent", "LiveSub/5.0")
                .build()
            fastHttpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val root = JSONObject(resp.body?.string().orEmpty())
                    val translated = root.optJSONObject("responseData")
                        ?.optString("translatedText", "")
                        .orEmpty()
                        .trim()
                    if (translated.isNotBlank() && !translated.contains("MYMEMORY WARNING", ignoreCase = true)) {
                        return@withContext translated
                    }
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "MyMemory 通道异常: ${e.message}")
        }

        ""
    }

    private fun normalizeLangTag(code: String): String {
        return when (code.lowercase()) {
            "zh", "zh-cn", "zh-hans" -> "zh-CN"
            "zh-tw", "zh-hk", "zh-hant" -> "zh-TW"
            "he", "iw" -> "iw"
            else -> code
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
