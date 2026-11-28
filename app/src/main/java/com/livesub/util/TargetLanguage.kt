package com.livesub.util

import java.util.Locale

enum class TargetLanguage(
    val code: String,
    val labelZh: String,
    val labelEn: String,
    val promptName: String
) {
    AUTO("auto", "跟随手机系统（自动）", "Follow System (Auto)", ""),
    ZH("zh", "简体中文", "Chinese (Simplified)", "Simplified Chinese"),
    EN("en", "英语 (English)", "English", "English"),
    JA("ja", "日语 (日本語)", "Japanese", "Japanese"),
    KO("ko", "韩语 (한국어)", "Korean", "Korean"),
    VI("vi", "越南语 (Tiếng Việt)", "Vietnamese", "Vietnamese"),
    TH("th", "泰语 (ไทย)", "Thai", "Thai"),
    ID("id", "印尼语 (Indonesia)", "Indonesian", "Indonesian"),
    FR("fr", "法语 (Français)", "French", "French"),
    DE("de", "德语 (Deutsch)", "German", "German"),
    ES("es", "西班牙语 (Español)", "Spanish", "Spanish"),
    RU("ru", "俄语 (Русский)", "Russian", "Russian"),
    AR("ar", "阿拉伯语 (العربية)", "Arabic", "Arabic");

    fun label(isEnglishUi: Boolean): String = if (isEnglishUi) labelEn else labelZh

    fun resolveCode(): String {
        if (this != AUTO) return code
        val sys = Locale.getDefault().language.lowercase(Locale.ROOT)
        return if (sys.isBlank()) "en" else sys
    }

    fun resolvePromptLanguageName(): String {
        val effCode = resolveCode()
        entries.firstOrNull { it != AUTO && it.code == effCode }?.let { return it.promptName }
        val display = Locale(effCode).getDisplayLanguage(Locale.ENGLISH)
        return display.ifBlank { "English" }
    }

    companion object {
        fun fromCode(code: String?): TargetLanguage {
            return entries.firstOrNull { it.code == code } ?: AUTO
        }

        fun defaultPromptFor(target: TargetLanguage): String {
            val effCode = target.resolveCode()
            if (effCode.startsWith("zh")) {
                return "你是实时直播字幕翻译。将输入的口语直接翻译为自然简洁的简体中文。仅输出译文，不要解释、不要加引号、不要重复上下文。"
            }
            val langName = target.resolvePromptLanguageName()
            return "You are a real-time live stream subtitle translator. Translate the spoken input directly into natural, concise $langName. Output only the translation with no explanations, quotes, or repeated context."
        }
    }
}
