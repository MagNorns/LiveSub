package com.livesub.net

enum class ApiProvider(
    val displayName: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val description: String
) {
    DEEPSEEK(
        displayName = "DeepSeek",
        defaultBaseUrl = "https://api.deepseek.com",
        defaultModel = "deepseek-chat",
        description = "单 Key 完成语音识别 + 翻译（官方直连）"
    ),
    OPENAI(
        displayName = "ChatGPT (OpenAI)",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        description = "Whisper 语音识别 + GPT 翻译"
    ),
    GEMINI(
        displayName = "Gemini (Google)",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        defaultModel = "gemini-2.0-flash",
        description = "原生音频多模态，单次请求极速直出双语"
    ),
    CLAUDE(
        displayName = "Claude (Anthropic)",
        defaultBaseUrl = "https://api.anthropic.com",
        defaultModel = "claude-3-5-haiku-latest",
        description = "Claude 翻译（语音识别将自动借用已填的 DeepSeek 或 OpenAI Key）"
    ),
    CUSTOM(
        displayName = "自定义 (OpenAI 兼容)",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        description = "兼容任意 OpenAI 格式中转站（/audio/transcriptions + /chat/completions）"
    );

    companion object {
        fun fromName(name: String?): ApiProvider {
            return entries.firstOrNull { it.name == name } ?: DEEPSEEK
        }
    }
}
