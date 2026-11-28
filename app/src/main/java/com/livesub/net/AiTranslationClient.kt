package com.livesub.net

import android.util.Base64
import android.util.Log
import com.livesub.util.PreferencesHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class SubtitleResult(
    val original: String,
    val translated: String
)

/**
 * 统一多厂商 AI 语音转写与翻译客户端
 * 支持：DeepSeek / ChatGPT (OpenAI) / Gemini / Claude / 自定义 OpenAI 兼容接口
 */
class AiTranslationClient(
    private val provider: ApiProvider,
    private val apiKey: String,
    private val baseUrl: String,
    private val model: String,
    private val systemPrompt: String,
    private val fallbackAsrProvider: ApiProvider? = null,
    private val fallbackAsrApiKey: String = "",
    private val fallbackAsrBaseUrl: String = ""
) {

    companion object {
        private const val TAG = "AiTranslationClient"
        private val MEDIA_TYPE_WAV = "audio/wav".toMediaType()
        private val MEDIA_TYPE_JSON = "application/json; charset=utf-8".toMediaType()

        fun fromPreferences(prefs: PreferencesHelper): AiTranslationClient {
            val provider = prefs.selectedProvider
            var fallbackProvider: ApiProvider? = null
            var fallbackKey = ""
            var fallbackUrl = ""

            if (provider == ApiProvider.CLAUDE) {
                val dsKey = prefs.getApiKey(ApiProvider.DEEPSEEK)
                val oaiKey = prefs.getApiKey(ApiProvider.OPENAI)
                when {
                    dsKey.isNotBlank() -> {
                        fallbackProvider = ApiProvider.DEEPSEEK
                        fallbackKey = dsKey
                        fallbackUrl = prefs.getBaseUrl(ApiProvider.DEEPSEEK)
                    }
                    oaiKey.isNotBlank() -> {
                        fallbackProvider = ApiProvider.OPENAI
                        fallbackKey = oaiKey
                        fallbackUrl = prefs.getBaseUrl(ApiProvider.OPENAI)
                    }
                }
            }

            return AiTranslationClient(
                provider = provider,
                apiKey = prefs.getApiKey(provider),
                baseUrl = prefs.getBaseUrl(provider),
                model = prefs.getModel(provider),
                systemPrompt = prefs.systemPrompt,
                fallbackAsrProvider = fallbackProvider,
                fallbackAsrApiKey = fallbackKey,
                fallbackAsrBaseUrl = fallbackUrl
            )
        }

        /**
         * 混合省钱模式专用：从已填写 API Key 的云端厂商中自动挑选一个用于纯文本翻译
         */
        fun fromAnyConfiguredCloud(prefs: PreferencesHelper): AiTranslationClient? {
            val candidates = listOf(
                ApiProvider.DEEPSEEK,
                ApiProvider.OPENAI,
                ApiProvider.GEMINI,
                ApiProvider.CLAUDE,
                ApiProvider.CUSTOM
            )
            val chosen = candidates.firstOrNull { prefs.getApiKey(it).isNotBlank() } ?: return null
            return AiTranslationClient(
                provider = chosen,
                apiKey = prefs.getApiKey(chosen),
                baseUrl = prefs.getBaseUrl(chosen),
                model = prefs.getModel(chosen),
                systemPrompt = prefs.systemPrompt
            )
        }
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun cleanUrl(url: String): String = url.trimEnd('/')

    /**
     * 统一入口：输入 WAV 音频，输出（原文, 译文）
     */
    suspend fun processAudioChunk(
        wavBytes: ByteArray,
        previousOriginal: String? = null,
        previousTranslated: String? = null
    ): Result<SubtitleResult?> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("${provider.displayName} API Key 未填写"))
        }

        // Gemini 原生音频多模态：单次请求直接完成转写 + 翻译
        if (provider == ApiProvider.GEMINI) {
            return@withContext processWithGeminiAudio(wavBytes, previousOriginal, previousTranslated)
        }

        // 第一步：语音转文字 (ASR)
        val asrResult = when (provider) {
            ApiProvider.DEEPSEEK -> transcribeWithDeepSeek(wavBytes, baseUrl, apiKey)
            ApiProvider.OPENAI, ApiProvider.CUSTOM -> transcribeWithOpenAiWhisper(wavBytes, baseUrl, apiKey)
            ApiProvider.CLAUDE -> {
                when (fallbackAsrProvider) {
                    ApiProvider.DEEPSEEK -> transcribeWithDeepSeek(wavBytes, fallbackAsrBaseUrl, fallbackAsrApiKey)
                    ApiProvider.OPENAI -> transcribeWithOpenAiWhisper(wavBytes, fallbackAsrBaseUrl, fallbackAsrApiKey)
                    else -> Result.failure(
                        IllegalStateException("Claude 无 ASR 接口，请先在 DeepSeek 或 ChatGPT 中填入 API Key")
                    )
                }
            }
            ApiProvider.GEMINI, ApiProvider.LOCAL_FREE -> Result.success("")
        }

        val originalText = asrResult.getOrElse { return@withContext Result.failure(it) }.trim()
        if (originalText.isBlank()) {
            return@withContext Result.success(null)
        }

        // 第二步：文本翻译
        val translateResult = translateTextOnly(originalText, previousOriginal, previousTranslated)
        val translatedText = translateResult.getOrElse { return@withContext Result.failure(it) }.trim()
        if (translatedText.isBlank()) {
            return@withContext Result.success(null)
        }

        Result.success(SubtitleResult(original = originalText, translated = translatedText))
    }

    /**
     * 纯文本翻译入口（供云端流程与“本地 ASR + 云端翻译”混合模式共用）
     */
    suspend fun translateTextOnly(
        originalText: String,
        previousOriginal: String? = null,
        previousTranslated: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        if (originalText.isBlank()) return@withContext Result.success("")
        when (provider) {
            ApiProvider.DEEPSEEK -> translateWithOpenAiCompat(
                url = "${cleanUrl(baseUrl)}/chat/completions",
                key = apiKey,
                modelName = model,
                currentText = originalText,
                previousOriginal = previousOriginal,
                previousTranslated = previousTranslated
            )
            ApiProvider.OPENAI, ApiProvider.CUSTOM -> {
                val base = cleanUrl(baseUrl)
                val endpoint = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
                translateWithOpenAiCompat(
                    url = endpoint,
                    key = apiKey,
                    modelName = model,
                    currentText = originalText,
                    previousOriginal = previousOriginal,
                    previousTranslated = previousTranslated
                )
            }
            ApiProvider.CLAUDE -> translateWithClaude(
                currentText = originalText,
                previousOriginal = previousOriginal,
                previousTranslated = previousTranslated
            )
            ApiProvider.GEMINI -> translateTextWithGemini(
                currentText = originalText,
                previousOriginal = previousOriginal,
                previousTranslated = previousTranslated
            )
            ApiProvider.LOCAL_FREE -> Result.success(originalText)
        }
    }

    private fun translateTextWithGemini(
        currentText: String,
        previousOriginal: String?,
        previousTranslated: String?
    ): Result<String> {
        val base = cleanUrl(baseUrl)
        val url = "$base/models/$model:generateContent?key=$apiKey"
        val prompt = "$systemPrompt\n\n${buildContextPrompt(currentText, previousOriginal, previousTranslated)}"

        val payload = JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", prompt) })
                    })
                })
            })
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.3)
                put("maxOutputTokens", 256)
            })
        }

        val request = Request.Builder()
            .url(url)
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(MEDIA_TYPE_JSON))
            .build()

        return executeAndParseText(request, "Gemini 翻译") { body ->
            JSONObject(body).optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text", "")
                ?.trim() ?: ""
        }
    }

    /**
     * DeepSeek Tool ASR API: POST {BaseUrl}/v1/tools/asr (仅传 file)
     */
    private fun transcribeWithDeepSeek(wavBytes: ByteArray, urlBase: String, key: String): Result<String> {
        val url = "${cleanUrl(urlBase)}/v1/tools/asr"
        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", "chunk.wav", wavBytes.toRequestBody(MEDIA_TYPE_WAV))
            .build()

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $key")
            .post(requestBody)
            .build()

        return executeAndParseText(request, "DeepSeek ASR") { body ->
            JSONObject(body).optString("text", "").trim()
        }
    }

    /**
     * OpenAI Whisper 兼容 ASR API: POST {BaseUrl}/audio/transcriptions
     */
    private fun transcribeWithOpenAiWhisper(wavBytes: ByteArray, urlBase: String, key: String): Result<String> {
        val base = cleanUrl(urlBase)
        val url = if (base.endsWith("/v1")) "$base/audio/transcriptions" else "$base/v1/audio/transcriptions"
        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", "chunk.wav", wavBytes.toRequestBody(MEDIA_TYPE_WAV))
            .addFormDataPart("model", "whisper-1")
            .build()

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $key")
            .post(requestBody)
            .build()

        return executeAndParseText(request, "Whisper ASR") { body ->
            JSONObject(body).optString("text", "").trim()
        }
    }

    /**
     * OpenAI / DeepSeek / 自定义兼容 Chat Completions
     */
    private fun translateWithOpenAiCompat(
        url: String,
        key: String,
        modelName: String,
        currentText: String,
        previousOriginal: String?,
        previousTranslated: String?
    ): Result<String> {
        val userContent = buildContextPrompt(currentText, previousOriginal, previousTranslated)
        val messagesArray = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", systemPrompt)
            })
            put(JSONObject().apply {
                put("role", "user")
                put("content", userContent)
            })
        }

        val payload = JSONObject().apply {
            put("model", modelName)
            put("temperature", 0.3)
            put("max_tokens", 256)
            put("stream", false)
            put("messages", messagesArray)
        }

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $key")
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(MEDIA_TYPE_JSON))
            .build()

        return executeAndParseText(request, "Chat 翻译") { body ->
            val json = JSONObject(body)
            val choices = json.optJSONArray("choices")
            if (choices != null && choices.length() > 0) {
                choices.getJSONObject(0).optJSONObject("message")?.optString("content", "")?.trim() ?: ""
            } else {
                ""
            }
        }
    }

    /**
     * Claude Messages API: POST {BaseUrl}/v1/messages
     */
    private fun translateWithClaude(
        currentText: String,
        previousOriginal: String?,
        previousTranslated: String?
    ): Result<String> {
        val base = cleanUrl(baseUrl)
        val url = if (base.endsWith("/v1/messages")) base else "$base/v1/messages"
        val userContent = buildContextPrompt(currentText, previousOriginal, previousTranslated)

        val payload = JSONObject().apply {
            put("model", model)
            put("max_tokens", 256)
            put("temperature", 0.3)
            put("system", systemPrompt)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", userContent)
                })
            })
        }

        val request = Request.Builder()
            .url(url)
            .addHeader("x-api-key", apiKey)
            .addHeader("anthropic-version", "2023-06-01")
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(MEDIA_TYPE_JSON))
            .build()

        return executeAndParseText(request, "Claude 翻译") { body ->
            val json = JSONObject(body)
            val contentArray = json.optJSONArray("content")
            if (contentArray != null && contentArray.length() > 0) {
                contentArray.getJSONObject(0).optString("text", "").trim()
            } else {
                ""
            }
        }
    }

    /**
     * Gemini 原生音频多模态 API: POST {BaseUrl}/models/{model}:generateContent?key={apiKey}
     */
    private fun processWithGeminiAudio(
        wavBytes: ByteArray,
        previousOriginal: String?,
        previousTranslated: String?
    ): Result<SubtitleResult?> {
        val base = cleanUrl(baseUrl)
        val url = "$base/models/$model:generateContent?key=$apiKey"
        val audioBase64 = Base64.encodeToString(wavBytes, Base64.NO_WRAP)

        val instruction = buildString {
            append(systemPrompt).append("\n")
            if (!previousOriginal.isNullOrBlank() && !previousTranslated.isNullOrBlank()) {
                append("[上一句原文]: ").append(previousOriginal).append("\n")
                append("[上一句译文]: ").append(previousTranslated).append("\n")
            }
            append("请听取这段音频并严格按以下 JSON 格式返回，不要输出 markdown 代码块或额外解释：\n")
            append("{\"original\": \"音频中的原话（若无有效人声留空）\", \"translated\": \"对应的简体中文译文（若无有效人声留空）\"}")
        }

        val parts = JSONArray().apply {
            put(JSONObject().apply {
                put("text", instruction)
            })
            put(JSONObject().apply {
                put("inline_data", JSONObject().apply {
                    put("mime_type", "audio/wav")
                    put("data", audioBase64)
                })
            })
        }

        val payload = JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("parts", parts)
                })
            })
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.2)
                put("maxOutputTokens", 300)
                put("responseMimeType", "application/json")
            })
        }

        val request = Request.Builder()
            .url(url)
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(MEDIA_TYPE_JSON))
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                val bodyString = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    val errMsg = formatApiError(response.code, bodyString)
                    Log.e(TAG, "Gemini 请求失败 HTTP ${response.code}: $bodyString")
                    return Result.failure(IOException(errMsg))
                }
                val json = JSONObject(bodyString)
                val candidates = json.optJSONArray("candidates")
                val rawText = candidates?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text", "")
                    ?.trim() ?: ""

                if (rawText.isBlank()) return Result.success(null)

                val cleaned = rawText
                    .removePrefix("```json")
                    .removePrefix("```")
                    .removeSuffix("```")
                    .trim()

                try {
                    val parsed = JSONObject(cleaned)
                    val orig = parsed.optString("original", "").trim()
                    val trans = parsed.optString("translated", "").trim()
                    if (orig.isBlank() && trans.isBlank()) {
                        Result.success(null)
                    } else {
                        Result.success(SubtitleResult(original = orig.ifBlank { trans }, translated = trans.ifBlank { orig }))
                    }
                } catch (_: Exception) {
                    Result.success(SubtitleResult(original = "", translated = cleaned))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Gemini 网络异常: ${e.message}")
            Result.failure(e)
        }
    }

    private fun buildContextPrompt(
        currentText: String,
        previousOriginal: String?,
        previousTranslated: String?
    ): String = buildString {
        if (!previousOriginal.isNullOrBlank() && !previousTranslated.isNullOrBlank()) {
            append("[上一句原文]: ").append(previousOriginal).append("\n")
            append("[上一句译文]: ").append(previousTranslated).append("\n")
            append("请基于上述上下文，仅翻译以下当前句：\n")
        }
        append(currentText)
    }

    private fun executeAndParseText(
        request: Request,
        label: String,
        parser: (String) -> String
    ): Result<String> {
        return try {
            httpClient.newCall(request).execute().use { response ->
                val bodyString = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    val errMsg = formatApiError(response.code, bodyString)
                    Log.e(TAG, "$label 失败 HTTP ${response.code}: $bodyString")
                    return Result.failure(IOException(errMsg))
                }
                Result.success(parser(bodyString))
            }
        } catch (e: Exception) {
            Log.e(TAG, "$label 异常: ${e.message}")
            Result.failure(e)
        }
    }

    private fun formatApiError(statusCode: Int, responseBody: String): String {
        return when (statusCode) {
            401 -> "API 401: Key 错误或未授权"
            402 -> "API 402: 账户余额不足"
            429 -> "API 429: 请求过于频繁"
            500, 502, 503 -> "API $statusCode: 服务端异常"
            else -> {
                try {
                    val json = JSONObject(responseBody)
                    val err = json.optJSONObject("error")
                    val msg = err?.optString("message", "") ?: ""
                    if (msg.isNotBlank()) "API $statusCode: $msg" else "API 错误 HTTP $statusCode"
                } catch (_: Exception) {
                    "API 错误 HTTP $statusCode"
                }
            }
        }
    }
}
