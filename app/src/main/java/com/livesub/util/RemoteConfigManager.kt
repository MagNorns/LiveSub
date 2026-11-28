package com.livesub.util

import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

data class SponsorConfig(
    val enabled: Boolean,
    val badgeZh: String,
    val badgeEn: String,
    val titleZh: String,
    val titleEn: String,
    val subtitleZh: String,
    val subtitleEn: String,
    val url: String
)

data class RemoteAppConfig(
    val latestVersionCode: Int,
    val latestVersionName: String,
    val updateUrl: String,
    val updateNoteZh: String,
    val updateNoteEn: String,
    val sponsor: SponsorConfig,
    val telemetryEnabled: Boolean,
    val telemetryEndpoint: String
)

/**
 * 零服务器远程配置、自动更新检测、原生推荐位与匿名日活统计管理器
 * 多源容灾拉取（jsDelivr 全球/国内 CDN + GitHub Raw），确保国内外均秒级可达
 */
class RemoteConfigManager(private val context: Context) {

    companion object {
        private const val TAG = "RemoteConfigManager"
        const val CURRENT_VERSION_CODE = 4
        const val CURRENT_VERSION_NAME = "4.0.0"

        private val CONFIG_URLS = listOf(
            "https://cdn.jsdelivr.net/gh/MagNorns/LiveSub@main/remote_config.json",
            "https://raw.githubusercontent.com/MagNorns/LiveSub/main/remote_config.json"
        )
        private const val PREF_REMOTE = "livesub_remote_meta"
        private const val KEY_ANON_ID = "anon_device_id"
        private const val KEY_LAST_PING_DAY = "last_ping_day"
    }

    private val metaPrefs = context.applicationContext.getSharedPreferences(PREF_REMOTE, Context.MODE_PRIVATE)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    suspend fun fetchConfig(): RemoteAppConfig? = withContext(Dispatchers.IO) {
        val ts = System.currentTimeMillis() / (1000 * 60 * 10) // 10 分钟粒度缓存穿透参数
        for (baseUrl in CONFIG_URLS) {
            try {
                val req = Request.Builder()
                    .url("$baseUrl?t=$ts")
                    .header("User-Agent", "LiveSub/$CURRENT_VERSION_NAME")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body?.string() ?: return@use
                    val parsed = parseConfig(JSONObject(body))
                    // 若远端开启了匿名统计，每日最多发送 1 次极简匿名心跳
                    if (parsed.telemetryEnabled && parsed.telemetryEndpoint.startsWith("http")) {
                        sendDailyAnonymousPingIfNeeded(parsed.telemetryEndpoint)
                    }
                    return@withContext parsed
                }
            } catch (e: Exception) {
                Log.d(TAG, "拉取配置源失败 ($baseUrl): ${e.message}")
            }
        }
        null
    }

    private fun parseConfig(json: JSONObject): RemoteAppConfig {
        val spObj = json.optJSONObject("sponsor")
        val sponsor = SponsorConfig(
            enabled = spObj?.optBoolean("enabled", false) ?: false,
            badgeZh = spObj?.optString("badge_zh", "推荐") ?: "推荐",
            badgeEn = spObj?.optString("badge_en", "Sponsor") ?: "Sponsor",
            titleZh = spObj?.optString("title_zh", "") ?: "",
            titleEn = spObj?.optString("title_en", "") ?: "",
            subtitleZh = spObj?.optString("subtitle_zh", "") ?: "",
            subtitleEn = spObj?.optString("subtitle_en", "") ?: "",
            url = spObj?.optString("url", "") ?: ""
        )
        val telObj = json.optJSONObject("telemetry")
        return RemoteAppConfig(
            latestVersionCode = json.optInt("latest_version_code", CURRENT_VERSION_CODE),
            latestVersionName = json.optString("latest_version_name", CURRENT_VERSION_NAME),
            updateUrl = json.optString("update_url", "https://github.com/MagNorns/LiveSub/releases"),
            updateNoteZh = json.optString("update_note_zh", ""),
            updateNoteEn = json.optString("update_note_en", ""),
            sponsor = sponsor,
            telemetryEnabled = telObj?.optBoolean("enabled", false) ?: false,
            telemetryEndpoint = telObj?.optString("endpoint", "") ?: ""
        )
    }

    /**
     * 隐私安全的每日匿名活跃统计（仅上报随机匿名 UUID、App 版本、系统语种与所选引擎类型，绝不含任何敏感信息）
     */
    private fun sendDailyAnonymousPingIfNeeded(endpoint: String) {
        try {
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            if (metaPrefs.getString(KEY_LAST_PING_DAY, "") == today) return

            var anonId = metaPrefs.getString(KEY_ANON_ID, null)
            if (anonId.isNullOrBlank()) {
                anonId = UUID.randomUUID().toString()
                metaPrefs.edit().putString(KEY_ANON_ID, anonId).apply()
            }

            val userPrefs = PreferencesHelper(context)
            val payload = JSONObject().apply {
                put("event", "daily_active")
                put("anon_id", anonId)
                put("app_version", CURRENT_VERSION_NAME)
                put("version_code", CURRENT_VERSION_CODE)
                put("sys_lang", Locale.getDefault().language)
                put("target_lang", userPrefs.targetLanguage.resolveCode())
                put("provider", userPrefs.selectedProvider.name)
                put("android_sdk", Build.VERSION.SDK_INT)
            }

            val req = Request.Builder()
                .url(endpoint)
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    metaPrefs.edit().putString(KEY_LAST_PING_DAY, today).apply()
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "匿名统计心跳忽略: ${e.message}")
        }
    }
}
