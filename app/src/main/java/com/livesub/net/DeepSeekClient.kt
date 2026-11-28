package com.livesub.net

import android.util.Log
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

/**
 * DeepSeek 官方 API 客户端
 * 全程单 API Key 完成：
 * 1. DeepSeek Tool ASR API (/v1/tools/asr)
 * 2. DeepSeek Chat Completions API (/chat/completions)
 */
class DeepSeekClient(
    private val apiKey: String,
    private val baseUrl: String = "https://api.deepseek.com",
    private val model: String = "deepseek-chat",
    private val systemPrompt: String
) {

    companion object {
        private const val TAG = "DeepSeekClient"
        private val MEDIA_TYPE_WAV = "audio/wav".toMediaType()
        private val MEDIA_TYPE_JSON = "application/json; charset=utf-8".toMediaType()
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private fun cleanBaseUrl(): String {
        return baseUrl.trimEnd('/')
    }

    /**
     * 第一步：语音转文字 (DeepSeek Tool ASR API)
     * POST {BaseUrl}/v1/tools/asr
     * 仅传二进制 file 字段（chunk.wav, audio/wav），不传 model 或 language
     */
    suspend fun transcribeAudio(wavBytes: ByteArray): Result<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("API Key 未设置"))
        }

        val url = "${cleanBaseUrl()}/v1/tools/asr"

        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                "chunk.wav",
                wavBytes.toRequestBody(MEDIA_TYPE_WAV)
            )
            .build()

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $apiKey")
            .post(requestBody)
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val bodyString = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    val errMsg = formatApiError(response.code, bodyString)
                    Log.e(TAG, "ASR 请求失败 HTTP ${response.code}: $bodyString")
                    return@withContext Result.failure(IOException(errMsg))
                }

                val json = JSONObject(bodyString)
                val text = json.optString("text", "").trim()
                Result.success(text)
            }
        } catch (e: Exception) {
            Log.e(TAG, "ASR 网络或解析异常: ${e.message}")
            Result.failure(e)
        }
    }

    /**
     * 第二步：口语翻译 (DeepSeek Chat Completions API)
     * POST {BaseUrl}/chat/completions
     */
    suspend fun translateText(
        currentText: String,
        previousOriginal: String? = null,
        previousTranslated: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        if (currentText.isBlank()) {
            return@withContext Result.success("")
        }

        val url = "${cleanBaseUrl()}/chat/completions"

        // 构造带前序上下文的用户 Prompt
        val userContent = buildString {
            if (!previousOriginal.isNullOrBlank() && !previousTranslated.isNullOrBlank()) {
                append("[上一句原文]: ").append(previousOriginal).append("\n")
                append("[上一句译文]: ").append(previousTranslated).append("\n")
                append("请基于上述上下文，仅翻译以下当前句：\n")
            }
            append(currentText)
        }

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
            put("model", model)
            put("temperature", 0.3)
            put("max_tokens", 256)
            put("stream", false)
            put("messages", messagesArray)
        }

        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(MEDIA_TYPE_JSON))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val bodyString = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    val errMsg = formatApiError(response.code, bodyString)
                    Log.e(TAG, "Chat 请求失败 HTTP ${response.code}: $bodyString")
                    return@withContext Result.failure(IOException(errMsg))
                }

                val json = JSONObject(bodyString)
                val choices = json.optJSONArray("choices")
                if (choices != null && choices.length() > 0) {
                    val firstChoice = choices.getJSONObject(0)
                    val message = firstChoice.optJSONObject("message")
                    val translated = message?.optString("content", "")?.trim() ?: ""
                    Result.success(translated)
                } else {
                    Result.failure(IOException("API 未返回有效 choices 节点"))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Chat 网络或解析异常: ${e.message}")
            Result.failure(e)
        }
    }

    private fun formatApiError(statusCode: Int, responseBody: String): String {
        return when (statusCode) {
            401 -> "API 401: Key 错误或未授权"
            402 -> "API 402: 账户余额不足"
            429 -> "API 429: 请求过于频繁 (Rate Limited)"
            500, 502, 503 -> "API $statusCode: DeepSeek 服务端异常"
            else -> {
                // 尝试提取 error.message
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
