package com.livesub.net

enum class ApiProvider(
    val displayName: String,
    val shortName: String,
    val shortNameEn: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val description: String,
    val descriptionEn: String
) {
    LOCAL_FREE(
        displayName = "本地免费",
        shortName = "本地免费",
        shortNameEn = "Local Free",
        defaultBaseUrl = "",
        defaultModel = "",
        description = "0 元免 API Key · 按手机内存自由挑选端侧语音模型，配套端侧离线翻译",
        descriptionEn = "Zero cost, no API key needed · Download an on-device ASR model with offline translation"
    ),
    DEEPSEEK(
        displayName = "DeepSeek",
        shortName = "DeepSeek",
        shortNameEn = "DeepSeek",
        defaultBaseUrl = "https://api.deepseek.com",
        defaultModel = "deepseek-chat",
        description = "单 Key 完成语音识别 + 翻译（官方直连，性价比极高）",
        descriptionEn = "Single API key for both ASR & Chat translation"
    ),
    OPENAI(
        displayName = "ChatGPT (OpenAI)",
        shortName = "ChatGPT",
        shortNameEn = "ChatGPT",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        description = "Whisper 语音识别 + GPT 翻译",
        descriptionEn = "Whisper ASR + GPT translation"
    ),
    GEMINI(
        displayName = "Gemini (Google)",
        shortName = "Gemini",
        shortNameEn = "Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        defaultModel = "gemini-2.0-flash",
        description = "原生音频多模态，单次请求极速直出双语",
        descriptionEn = "Native audio multimodal, single ultra-fast request"
    ),
    CLAUDE(
        displayName = "Claude (Anthropic)",
        shortName = "Claude",
        shortNameEn = "Claude",
        defaultBaseUrl = "https://api.anthropic.com",
        defaultModel = "claude-3-5-haiku-latest",
        description = "Claude 翻译（语音识别将自动借用已填的 DeepSeek 或 OpenAI Key）",
        descriptionEn = "Claude translation (uses DeepSeek or OpenAI key for ASR)"
    ),
    CUSTOM(
        displayName = "自定义 (OpenAI 兼容)",
        shortName = "自定义",
        shortNameEn = "Custom",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        description = "兼容任意 OpenAI 格式中转站（/audio/transcriptions + /chat/completions）",
        descriptionEn = "Compatible with any OpenAI-format proxy endpoint"
    );

    fun label(isEn: Boolean): String = if (isEn) shortNameEn else shortName
    fun desc(isEn: Boolean): String = if (isEn) descriptionEn else description

    companion object {
        val cloudProviders: List<ApiProvider> = listOf(DEEPSEEK, OPENAI, GEMINI, CLAUDE, CUSTOM)

        fun fromName(name: String?): ApiProvider {
            return entries.firstOrNull { it.name == name } ?: LOCAL_FREE
        }
    }
}
