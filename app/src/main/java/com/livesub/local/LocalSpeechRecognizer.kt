package com.livesub.local

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

/**
 * 端侧离线语音识别引擎（基于 Sherpa-ONNX）
 * 支持 SenseVoice Small 与 Whisper Tiny / Base
 */
class LocalSpeechRecognizer(
    context: Context,
    private val spec: LocalModelSpec
) {
    companion object {
        private const val TAG = "LocalSpeechRecognizer"
        private const val WAV_HEADER_SIZE = 44
        private const val SAMPLE_RATE = 16000
    }

    private val modelManager = LocalModelManager(context)
    private var recognizer: OfflineRecognizer? = null
    private var tinyAsrHandle: Long = 0L

    @Synchronized
    fun init(): Result<Unit> {
        if (spec.engineType == LocalAsrType.TINY_ASR) {
            if (tinyAsrHandle != 0L) return Result.success(Unit)
            if (!TinyAsrNative.isAvailable) {
                return Result.failure(IllegalStateException("TinyASR 原生库未就绪"))
            }
            if (!modelManager.isDownloaded(spec)) {
                return Result.failure(IllegalStateException("本地模型「${spec.name}」尚未下载"))
            }
            val dir = modelManager.getModelDir(spec)
            val asrPath = File(dir, spec.files[0].fileName).absolutePath
            val vadPath = File(dir, spec.files[1].fileName).absolutePath
            val handle = TinyAsrNative.nativeLoad(asrPath, vadPath)
            if (handle == 0L) {
                return Result.failure(IllegalStateException("TinyASR 模型加载失败"))
            }
            tinyAsrHandle = handle
            Log.i(TAG, "TinyASR 本地模型初始化成功: ${spec.name}")
            return Result.success(Unit)
        }

        if (recognizer != null) return Result.success(Unit)
        if (!modelManager.isDownloaded(spec)) {
            return Result.failure(IllegalStateException("本地模型「${spec.name}」尚未下载"))
        }

        val dir = modelManager.getModelDir(spec)
        return try {
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            val modelConfig = when (spec.engineType) {
                LocalAsrType.TINY_ASR -> error("Handled above")
                LocalAsrType.SENSE_VOICE -> {
                    OfflineModelConfig(
                        senseVoice = OfflineSenseVoiceModelConfig(
                            model = File(dir, spec.files[0].fileName).absolutePath,
                            language = "auto",
                            useInverseTextNormalization = true
                        ),
                        tokens = File(dir, spec.files[1].fileName).absolutePath,
                        numThreads = threads,
                        debug = false
                    )
                }
                LocalAsrType.WHISPER -> {
                    OfflineModelConfig(
                        whisper = OfflineWhisperModelConfig(
                            encoder = File(dir, spec.files[0].fileName).absolutePath,
                            decoder = File(dir, spec.files[1].fileName).absolutePath,
                            language = "",
                            task = "transcribe"
                        ),
                        tokens = File(dir, spec.files[2].fileName).absolutePath,
                        numThreads = threads,
                        debug = false
                    )
                }
            }

            val config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = modelConfig
            )

            recognizer = OfflineRecognizer(assetManager = null, config = config)
            Log.i(TAG, "本地模型初始化成功: ${spec.name} (threads=$threads)")
            Result.success(Unit)
        } catch (t: Throwable) {
            Log.e(TAG, "初始化本地模型失败: ${t.message}", t)
            Result.failure(RuntimeException(t.message ?: t.javaClass.simpleName, t))
        }
    }

    suspend fun transcribeWav(wavBytes: ByteArray): Result<String> = withContext(Dispatchers.Default) {
        if (wavBytes.size <= WAV_HEADER_SIZE) {
            return@withContext Result.success("")
        }

        if (spec.engineType == LocalAsrType.TINY_ASR) {
            if (tinyAsrHandle == 0L) {
                val initRes = init()
                if (initRes.isFailure) {
                    return@withContext Result.failure(initRes.exceptionOrNull() ?: IllegalStateException("TinyASR 初始化失败"))
                }
            }
            return@withContext try {
                val samples = wavToFloatSamples(wavBytes)
                val rawJson = TinyAsrNative.nativeTranscribe(tinyAsrHandle, spec.tinyAsrLangCode, samples)
                val parsed = parseTinyAsrWordsJson(rawJson)
                Result.success(parsed)
            } catch (e: Exception) {
                Log.e(TAG, "TinyASR 离线识别异常: ${e.message}", e)
                Result.failure(e)
            }
        }

        val engine = recognizer ?: run {
            val initRes = init()
            if (initRes.isFailure) {
                return@withContext Result.failure(initRes.exceptionOrNull() ?: IllegalStateException("本地引擎初始化失败"))
            }
            recognizer!!
        }

        return@withContext try {
            val samples = wavToFloatSamples(wavBytes)
            val stream = engine.createStream()
            try {
                stream.acceptWaveform(samples, sampleRate = SAMPLE_RATE)
                engine.decode(stream)
                val text = engine.getResult(stream).text
                    .replace(Regex("<\\|[^|]+\\|>"), "")
                    .trim()
                Result.success(text)
            } finally {
                stream.release()
            }
        } catch (e: Exception) {
            Log.e(TAG, "本地离线识别异常: ${e.message}", e)
            Result.failure(e)
        }
    }

    private fun wavToFloatSamples(wavBytes: ByteArray): FloatArray {
        val pcmLen = wavBytes.size - WAV_HEADER_SIZE
        val sampleCount = pcmLen / 2
        val floats = FloatArray(sampleCount)
        var offset = WAV_HEADER_SIZE
        for (i in 0 until sampleCount) {
            val low = wavBytes[offset].toInt() and 0xFF
            val high = wavBytes[offset + 1].toInt()
            val sample = ((high shl 8) or low).toShort()
            floats[i] = sample / 32768.0f
            offset += 2
        }
        return floats
    }

    private fun parseTinyAsrWordsJson(rawLines: String): String {
        if (rawLines.isBlank()) return ""
        val sb = StringBuilder()
        val isCjk = spec.tinyAsrLangCode in setOf("zh", "ja", "ko")
        for (line in rawLines.lineSequence()) {
            val trimmed = line.trim()
            if (!trimmed.startsWith("[")) continue
            try {
                val arr = JSONArray(trimmed)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val word = obj.optString("text", "")
                    if (word.isEmpty()) continue
                    val join = obj.optBoolean("join", false)
                    if (sb.isEmpty() || join || isCjk) {
                        sb.append(word)
                    } else {
                        sb.append(' ').append(word)
                    }
                }
            } catch (_: Exception) {
            }
        }
        return sb.toString().trim()
    }

    @Synchronized
    fun release() {
        try {
            recognizer?.release()
        } catch (e: Exception) {
            Log.e(TAG, "释放本地识别引擎异常: ${e.message}")
        } finally {
            recognizer = null
        }
        if (tinyAsrHandle != 0L) {
            try {
                TinyAsrNative.nativeFree(tinyAsrHandle)
            } catch (e: Exception) {
                Log.e(TAG, "释放 TinyASR 引擎异常: ${e.message}")
            } finally {
                tinyAsrHandle = 0L
            }
        }
    }
}
