package com.livesub.local

enum class LocalAsrType {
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
    val badgeBgHex: String,
    val badgeTextHex: String,
    val sizeLabel: String,
    val ramLabel: String,
    val languages: String,
    val description: String,
    val engineType: LocalAsrType,
    val files: List<ModelFileSpec>
)

object LocalModelCatalog {
    val models: List<LocalModelSpec> = listOf(
        LocalModelSpec(
            id = "sensevoice_small",
            name = "SenseVoice Small",
            vendor = "Alibaba FunAudioLLM",
            badge = "全能推荐",
            badgeBgHex = "#E8F3FF",
            badgeTextHex = "#007AFF",
            sizeLabel = "~228 MB",
            ramLabel = "6GB+ 流畅",
            languages = "中 / 英 / 日 / 韩 / 粤 自动识别",
            description = "专为亚洲多语种直播优化，手机 CPU 识别极快（<0.3秒）且自带标点，看外语直播首选。",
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
            badgeBgHex = "#E8F8EE",
            badgeTextHex = "#248A3D",
            sizeLabel = "~75 MB",
            ramLabel = "4GB+ 可用",
            languages = "多语种（英语表现极佳）",
            description = "体积最小、最省内存与电量，适合小内存或老机型；看英文直播、YouTube 视频非常轻快。",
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
            badgeBgHex = "#F3ECFF",
            badgeTextHex = "#6E40C9",
            sizeLabel = "~145 MB",
            ramLabel = "6GB+ 流畅",
            languages = "99 种语言（欧美语种更准）",
            description = "比 Tiny 识别准确度更高、抗口音更强，适合英语、法语、德语、西班牙语等欧美直播间。",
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
