package com.livesub.util

import android.content.Context
import android.content.SharedPreferences
import com.livesub.net.ApiProvider
import java.util.Locale

class PreferencesHelper(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    var selectedProvider: ApiProvider
        get() {
            val saved = prefs.getString(KEY_PROVIDER, null)
            if (saved != null) return ApiProvider.fromName(saved)
            // 老用户若已配置过 DeepSeek Key 默认沿用 DeepSeek；新安装用户默认直接进入“本地免费”
            val hasLegacyDs = !prefs.getString(KEY_API_KEY, "").isNullOrBlank()
            return if (hasLegacyDs) ApiProvider.DEEPSEEK else ApiProvider.LOCAL_FREE
        }
        set(value) = prefs.edit().putString(KEY_PROVIDER, value.name).apply()

    fun getApiKey(provider: ApiProvider): String {
        val scoped = prefs.getString("${KEY_API_KEY}_${provider.name}", null)
        if (scoped != null) return scoped
        // 兼容旧版本 DeepSeek 配置，避免升级后重填
        if (provider == ApiProvider.DEEPSEEK) {
            return prefs.getString(KEY_API_KEY, "") ?: ""
        }
        return ""
    }

    fun setApiKey(provider: ApiProvider, value: String) {
        prefs.edit().putString("${KEY_API_KEY}_${provider.name}", value.trim()).apply()
    }

    fun getBaseUrl(provider: ApiProvider): String {
        val scoped = prefs.getString("${KEY_BASE_URL}_${provider.name}", null)
        if (!scoped.isNullOrBlank()) return scoped
        if (provider == ApiProvider.DEEPSEEK) {
            val legacy = prefs.getString(KEY_BASE_URL, null)
            if (!legacy.isNullOrBlank()) return legacy
        }
        return provider.defaultBaseUrl
    }

    fun setBaseUrl(provider: ApiProvider, value: String) {
        prefs.edit().putString("${KEY_BASE_URL}_${provider.name}", value.trim()).apply()
    }

    fun getModel(provider: ApiProvider): String {
        val scoped = prefs.getString("${KEY_MODEL}_${provider.name}", null)
        if (!scoped.isNullOrBlank()) return scoped
        if (provider == ApiProvider.DEEPSEEK) {
            val legacy = prefs.getString(KEY_MODEL, null)
            if (!legacy.isNullOrBlank()) return legacy
        }
        return provider.defaultModel
    }

    fun setModel(provider: ApiProvider, value: String) {
        prefs.edit().putString("${KEY_MODEL}_${provider.name}", value.trim()).apply()
    }

    // 快捷访问当前选中厂商的配置
    var apiKey: String
        get() = getApiKey(selectedProvider)
        set(value) = setApiKey(selectedProvider, value)

    var baseUrl: String
        get() = getBaseUrl(selectedProvider)
        set(value) = setBaseUrl(selectedProvider, value)

    var model: String
        get() = getModel(selectedProvider)
        set(value) = setModel(selectedProvider, value)

    var appLanguage: String
        get() {
            val saved = prefs.getString(KEY_APP_LANG, null)
            if (saved != null) return saved
            return if (Locale.getDefault().language.startsWith("zh")) "zh" else "en"
        }
        set(value) = prefs.edit().putString(KEY_APP_LANG, value).apply()

    val isEnglishUi: Boolean
        get() = appLanguage == "en"

    var targetLanguage: TargetLanguage
        get() = TargetLanguage.fromCode(prefs.getString(KEY_TARGET_LANG, TargetLanguage.AUTO.code))
        set(value) = prefs.edit().putString(KEY_TARGET_LANG, value.code).apply()

    var systemPrompt: String
        get() {
            val saved = prefs.getString(KEY_PROMPT, null)
            return if (saved.isNullOrBlank()) {
                TargetLanguage.defaultPromptFor(targetLanguage)
            } else {
                saved
            }
        }
        set(value) = prefs.edit().putString(KEY_PROMPT, value.trim()).apply()

    fun resetPromptToTargetDefault() {
        prefs.edit().remove(KEY_PROMPT).apply()
    }

    var useMic: Boolean
        get() = prefs.getBoolean(KEY_USE_MIC, false)
        set(value) = prefs.edit().putBoolean(KEY_USE_MIC, value).apply()

    var bilingual: Boolean
        get() = prefs.getBoolean(KEY_BILINGUAL, false)
        set(value) = prefs.edit().putBoolean(KEY_BILINGUAL, value).apply()

    var fontSizeSp: Int
        get() = prefs.getInt(KEY_FONT_SIZE, 16)
        set(value) = prefs.edit().putInt(KEY_FONT_SIZE, value).apply()

    var opacityPercent: Int
        get() = prefs.getInt(KEY_OPACITY, 75)
        set(value) = prefs.edit().putInt(KEY_OPACITY, value).apply()

    var christmasSnowEnabled: Boolean
        get() = prefs.getBoolean(KEY_CHRISTMAS_SNOW, true)
        set(value) = prefs.edit().putBoolean(KEY_CHRISTMAS_SNOW, value).apply()

    var overlayWidthDp: Int
        get() = prefs.getInt(KEY_OVERLAY_WIDTH_DP, 320)
        set(value) = prefs.edit().putInt(KEY_OVERLAY_WIDTH_DP, value).apply()

    var overlayHeightDp: Int
        get() = prefs.getInt(KEY_OVERLAY_HEIGHT_DP, 200)
        set(value) = prefs.edit().putInt(KEY_OVERLAY_HEIGHT_DP, value).apply()

    var selectedLocalModelId: String
        get() = prefs.getString(KEY_LOCAL_MODEL_ID, "sensevoice_small") ?: "sensevoice_small"
        set(value) = prefs.edit().putString(KEY_LOCAL_MODEL_ID, value).apply()

    var localHybridUseCloudTranslate: Boolean
        get() = prefs.getBoolean(KEY_LOCAL_HYBRID_CLOUD, false)
        set(value) = prefs.edit().putBoolean(KEY_LOCAL_HYBRID_CLOUD, value).apply()

    var hybridCloudProvider: ApiProvider
        get() {
            val saved = prefs.getString(KEY_HYBRID_CLOUD_PROVIDER, null)
            val parsed = ApiProvider.entries.firstOrNull { it.name == saved && it != ApiProvider.LOCAL_FREE }
            if (parsed != null) return parsed
            // 自动优先选中第一个已填写 Key 的云端厂商
            return ApiProvider.cloudProviders.firstOrNull { getApiKey(it).isNotBlank() } ?: ApiProvider.DEEPSEEK
        }
        set(value) {
            if (value != ApiProvider.LOCAL_FREE) {
                prefs.edit().putString(KEY_HYBRID_CLOUD_PROVIDER, value.name).apply()
            }
        }

    companion object {
        private const val PREF_NAME = "livesub_settings"
        private const val KEY_PROVIDER = "selected_provider"
        private const val KEY_API_KEY = "api_key"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_MODEL = "model"
        private const val KEY_PROMPT = "prompt"
        private const val KEY_USE_MIC = "use_mic"
        private const val KEY_BILINGUAL = "bilingual"
        private const val KEY_FONT_SIZE = "font_size"
        private const val KEY_OPACITY = "opacity"
        private const val KEY_OVERLAY_WIDTH_DP = "overlay_width_dp"
        private const val KEY_OVERLAY_HEIGHT_DP = "overlay_height_dp"
        private const val KEY_LOCAL_MODEL_ID = "local_model_id"
        private const val KEY_LOCAL_HYBRID_CLOUD = "local_hybrid_cloud"
        private const val KEY_HYBRID_CLOUD_PROVIDER = "hybrid_cloud_provider"
        private const val KEY_APP_LANG = "app_language"
        private const val KEY_TARGET_LANG = "target_language"
        private const val KEY_CHRISTMAS_SNOW = "christmas_snow_enabled"

        const val DEFAULT_PROMPT = "你是实时直播字幕翻译。将输入的口语直接翻译为自然简洁的简体中文。仅输出译文，不要解释、不要加引号、不要重复上下文。"
    }
}
