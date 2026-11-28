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

    @Synchronized
    fun init(): Result<Unit> {
        if (recognizer != null) return Result.success(Unit)
        if (!modelManager.isDownloaded(spec)) {
            return Result.failure(IllegalStateException("本地模型「${spec.name}」尚未下载"))
        }

        val dir = modelManager.getModelDir(spec)
        return try {
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            val modelConfig = when (spec.engineType) {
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
        val engine = recognizer ?: run {
            val initRes = init()
            if (initRes.isFailure) {
                return@withContext Result.failure(initRes.exceptionOrNull() ?: IllegalStateException("本地引擎初始化失败"))
            }
            recognizer!!
        }

        if (wavBytes.size <= WAV_HEADER_SIZE) {
            return@withContext Result.success("")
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

    @Synchronized
    fun release() {
        try {
            recognizer?.release()
        } catch (e: Exception) {
            Log.e(TAG, "释放本地识别引擎异常: ${e.message}")
        } finally {
            recognizer = null
        }
    }
}
