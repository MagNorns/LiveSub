package com.livesub.local

enum class LocalAsrType {
    TINY_ASR,
    SENSE_VOICE,
    WHISPER
}

data class ModelFileSpec(
    val fileName: String,
    val hfPath: String
)

data class LocalModelSpec(
    val id: String,
    val name: String,
    val vendor: String,
    val badge: String,
    val badgeEn: String,
    val sizeLabel: String,
    val ramLabel: String,
    val ramLabelEn: String,
    val languages: String,
    val languagesEn: String,
    val description: String,
    val descriptionEn: String,
    val engineType: LocalAsrType,
    val files: List<ModelFileSpec>,
    val tinyAsrLangCode: String = "en"
)

object LocalModelCatalog {
    val models: List<LocalModelSpec> = listOf(
        LocalModelSpec(
            id = "tinyasr_en",
            name = "TinyASR · 30MB",
            vendor = "Telegram TinyASR (Apache 2.0)",
            badge = "超轻推荐",
            badgeEn = "Recommended",
            sizeLabel = "~32 MB",
            ramLabel = "46MB 内存",
            ramLabelEn = "46MB RAM",
            languages = "英语 / 西 / 意 / 葡（内置 VAD + 标点）",
            languagesEn = "EN / ES / IT / PT (Built-in VAD + Punct)",
            description = "Telegram 开源超轻量离线引擎，仅 30MB 极速下载，自带标点与抗噪，听英文直播 / X Space 首选。",
            descriptionEn = "Ultra-lightweight 30MB offline streaming ASR with punctuation & VAD — ideal for English livestreams.",
            engineType = LocalAsrType.TINY_ASR,
            tinyAsrLangCode = "en",
            files = listOf(
                ModelFileSpec(
                    fileName = "en-es-it-pt.tzf",
                    hfPath = "TelegramMessenger/TinyASR/resolve/main/models/en-es-it-pt.tzf.gz"
                ),
                ModelFileSpec(
                    fileName = "silero_vad.onnx",
                    hfPath = "TelegramMessenger/TinyASR/resolve/main/models/silero_vad.onnx.gz"
                )
            )
        ),
        LocalModelSpec(
            id = "sensevoice_small",
            name = "SenseVoice Small",
            vendor = "Alibaba FunAudioLLM",
            badge = "亚洲多语",
            badgeEn = "Asian Multi",
            sizeLabel = "~228 MB",
            ramLabel = "6GB+ 流畅",
            ramLabelEn = "6GB+ RAM",
            languages = "中 / 英 / 日 / 韩 / 粤 自动识别",
            languagesEn = "ZH / EN / JA / KO / YUE Auto-detect",
            description = "专为亚洲多语种直播优化，手机 CPU 识别极快（<0.3秒）且自带标点，看外语直播首选。",
            descriptionEn = "Ultra-fast (<0.3s on CPU) with punctuation for Asian & English live streams.",
            engineType = LocalAsrType.SENSE_VOICE,
            files = listOf(
                ModelFileSpec(
                    fileName = "model.int8.onnx",
                    hfPath = "csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main/model.int8.onnx"
                ),
                ModelFileSpec(
                    fileName = "tokens.txt",
                    hfPath = "csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main/tokens.txt"
                )
            )
        ),
        LocalModelSpec(
            id = "whisper_tiny",
            name = "Whisper Tiny (int8)",
            vendor = "OpenAI Whisper",
            badge = "超省内存",
            badgeEn = "Ultra Light",
            sizeLabel = "~75 MB",
            ramLabel = "4GB+ 可用",
            ramLabelEn = "4GB+ RAM",
            languages = "多语种（英语表现极佳）",
            languagesEn = "Multilingual (Best for English)",
            description = "体积最小、最省内存与电量，适合小内存或老机型；看英文直播、YouTube 视频非常轻快。",
            descriptionEn = "Smallest footprint & lowest battery use, great for older phones and English streams.",
            engineType = LocalAsrType.WHISPER,
            files = listOf(
                ModelFileSpec(
                    fileName = "tiny-encoder.int8.onnx",
                    hfPath = "csukuangfj/sherpa-onnx-whisper-tiny/resolve/main/tiny-encoder.int8.onnx"
                ),
                ModelFileSpec(
                    fileName = "tiny-decoder.int8.onnx",
                    hfPath = "csukuangfj/sherpa-onnx-whisper-tiny/resolve/main/tiny-decoder.int8.onnx"
                ),
                ModelFileSpec(
                    fileName = "tiny-tokens.txt",
                    hfPath = "csukuangfj/sherpa-onnx-whisper-tiny/resolve/main/tiny-tokens.txt"
                )
            )
        ),
        LocalModelSpec(
            id = "whisper_base",
            name = "Whisper Base (int8)",
            vendor = "OpenAI Whisper",
            badge = "均衡进阶",
            badgeEn = "Balanced",
            sizeLabel = "~145 MB",
            ramLabel = "6GB+ 流畅",
            ramLabelEn = "6GB+ RAM",
            languages = "99 种语言（欧美语种更准）",
            languagesEn = "99 Languages (Higher Accuracy)",
            description = "比 Tiny 识别准确度更高、抗口音更强，适合英语、法语、德语、西班牙语等欧美直播间。",
            descriptionEn = "Higher accuracy and accent robustness for European & global streams.",
            engineType = LocalAsrType.WHISPER,
            files = listOf(
                ModelFileSpec(
                    fileName = "base-encoder.int8.onnx",
                    hfPath = "csukuangfj/sherpa-onnx-whisper-base/resolve/main/base-encoder.int8.onnx"
                ),
                ModelFileSpec(
                    fileName = "base-decoder.int8.onnx",
                    hfPath = "csukuangfj/sherpa-onnx-whisper-base/resolve/main/base-decoder.int8.onnx"
                ),
                ModelFileSpec(
                    fileName = "base-tokens.txt",
                    hfPath = "csukuangfj/sherpa-onnx-whisper-base/resolve/main/base-tokens.txt"
                )
            )
        )
    )

    fun findById(id: String?): LocalModelSpec {
        return models.firstOrNull { it.id == id } ?: models.first()
    }
}
