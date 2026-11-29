package com.livesub.util

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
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
    val apkUrl: String,
    val updateUrl: String,
    val updateNoteZh: String,
    val updateNoteEn: String,
    val sponsor: SponsorConfig,
    val telemetryEnabled: Boolean,
    val telemetryEndpoint: String
)

/**
 * 零服务器远程配置、应用内直装更新（In-App APK Download & Install）、原生推荐位与匿名日活管理器
 */
class RemoteConfigManager(private val context: Context) {

    companion object {
        private const val TAG = "RemoteConfigManager"
        const val CURRENT_VERSION_CODE = 8
        const val CURRENT_VERSION_NAME = "5.0.3"

        private val CONFIG_URLS = listOf(
            "https://cdn.jsdelivr.net/gh/MagNorns/LiveSub@main/remote_config.json",
            "https://fastly.jsdelivr.net/gh/MagNorns/LiveSub@main/remote_config.json",
            "https://raw.githubusercontent.com/MagNorns/LiveSub/main/remote_config.json"
        )
        private const val PREF_REMOTE = "livesub_remote_meta"
        private const val KEY_ANON_ID = "anon_device_id"
        private const val KEY_LAST_PING_DAY = "last_ping_day"
    }

    private val metaPrefs = context.applicationContext.getSharedPreferences(PREF_REMOTE, Context.MODE_PRIVATE)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun fetchConfig(): RemoteAppConfig? = withContext(Dispatchers.IO) {
        val ts = System.currentTimeMillis() / (1000 * 60 * 10)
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

    /**
     * 应用内直接下载新版 APK 并返回本地文件，无需跳出浏览器（自带国内加速镜像多路兜底）
     */
    suspend fun downloadUpdateApk(
        apkUrl: String,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply {
            if (!exists()) mkdirs()
        }
        val destFile = File(dir, "LiveSub-update.apk")
        val tmpFile = File(dir, "LiveSub-update.apk.tmp")

        val candidates = if (apkUrl.startsWith("https://github.com/")) {
            listOf(
                apkUrl,
                "https://ghfast.top/$apkUrl",
                "https://gh-proxy.com/$apkUrl"
            )
        } else {
            listOf(apkUrl)
        }

        var lastError: Exception? = null
        for (candidate in candidates) {
            try {
                if (tmpFile.exists()) tmpFile.delete()
                val req = Request.Builder()
                    .url(candidate)
                    .header("User-Agent", "LiveSub/$CURRENT_VERSION_NAME")
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IOException("HTTP ${resp.code}")
                    }
                    val body = resp.body ?: throw IOException("Empty body")
                    val total = body.contentLength()
                    body.byteStream().use { input ->
                        tmpFile.outputStream().use { output ->
                            val buf = ByteArray(16 * 1024)
                            var read: Int
                            var sum = 0L
                            var lastNotify = 0L
                            while (input.read(buf).also { read = it } != -1) {
                                output.write(buf, 0, read)
                                sum += read
                                val now = System.currentTimeMillis()
                                if (total > 0 && now - lastNotify >= 120L) {
                                    lastNotify = now
                                    onProgress(((sum * 100) / total).toInt().coerceIn(0, 100))
                                }
                            }
                        }
                    }
                }

                // 校验文件大于 1MB，防止代理节点返回 HTML 错误页导致安装包损坏
                if (!tmpFile.exists() || tmpFile.length() < 1024L * 1024L) {
                    throw IOException("Invalid APK file size")
                }

                if (destFile.exists()) destFile.delete()
                tmpFile.renameTo(destFile)
                onProgress(100)
                return@withContext Result.success(destFile)
            } catch (e: Exception) {
                Log.w(TAG, "更新通道尝试失败 ($candidate): ${e.message}")
                lastError = e
            }
        }

        Result.failure(lastError ?: IOException("All update mirrors failed"))
    }

    /**
     * 调起 Android 原生安装器无缝覆盖安装（保留全部数据）
     */
    fun installApk(apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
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
            apkUrl = json.optString("apk_url", "").trim(),
            updateUrl = json.optString("update_url", "https://github.com/MagNorns/LiveSub/releases"),
            updateNoteZh = json.optString("update_note_zh", ""),
            updateNoteEn = json.optString("update_note_en", ""),
            sponsor = sponsor,
            telemetryEnabled = telObj?.optBoolean("enabled", false) ?: false,
            telemetryEndpoint = telObj?.optString("endpoint", "") ?: ""
        )
    }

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
