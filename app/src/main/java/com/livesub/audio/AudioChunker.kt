package com.livesub.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 音频采集与省费断句切片器
 * 16000Hz, 单声道, 16-bit PCM
 * 支持：系统内录 (AudioPlaybackCapture，含低音量自动数字增益 + 禁内录检测) 与 麦克风收音
 */
class AudioChunker(
    private val mediaProjection: MediaProjection? = null,
    private val useMic: Boolean = false,
    private val onInternalSilenceHint: ((Boolean) -> Unit)? = null
) {

    companion object {
        private const val TAG = "AudioChunker"
        const val SAMPLE_RATE = 16000
        const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        // 100ms 对应的采样点数与字节数 (16000 * 0.1s = 1600 samples = 3200 bytes)
        private const val FRAME_MS = 100
        private const val BYTES_PER_SAMPLE = 2
        private const val FRAME_BYTES = (SAMPLE_RATE * FRAME_MS / 1000) * BYTES_PER_SAMPLE

        // 麦克风需过滤环境底噪；纯数字系统内录底噪为 0，使用低阈值以兼容小米/澎湃等低外放音量衰减场景
        private const val MIC_VOICE_RMS_THRESHOLD = 250.0
        private const val INTERNAL_VOICE_RMS_THRESHOLD = 14.0

        // 断句判定常数
        private const val MIN_CHUNK_DURATION_MS = 800L
        private const val SILENCE_SPLIT_DURATION_MS = 600L
        private const val MIN_SPEECH_DURATION_BEFORE_SILENCE_MS = 1500L
        private const val MAX_CHUNK_DURATION_MS = 5000L
    }

    // 缓冲队列容量为 2，积压超过 2 条自动丢弃最旧数据，保证低延迟优先展示最新画面
    val chunkChannel = Channel<ByteArray>(
        capacity = 2,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private var audioRecord: AudioRecord? = null
    private var recordingJob: Job? = null
    @Volatile
    private var isRecording = false
    @Volatile
    private var usingInternalPlaybackCapture = false
    @Volatile
    var isPaused = false

    @SuppressLint("MissingPermission")
    fun start(scope: CoroutineScope) {
        if (isRecording) return

        val minBufSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        val bufferSize = (minBufSize * 2).coerceAtLeast(FRAME_BYTES * 4)

        usingInternalPlaybackCapture = false
        audioRecord = if (!useMic && mediaProjection != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val captureConfig = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()

                val audioFormat = AudioFormat.Builder()
                    .setEncoding(AUDIO_FORMAT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(CHANNEL_CONFIG)
                    .build()

                val built = AudioRecord.Builder()
                    .setAudioPlaybackCaptureConfig(captureConfig)
                    .setAudioFormat(audioFormat)
                    .setBufferSizeInBytes(bufferSize)
                    .build()
                usingInternalPlaybackCapture = true
                built
            } catch (e: Exception) {
                Log.e(TAG, "AudioPlaybackCapture 失败，自动降级为麦克风: ${e.message}")
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    CHANNEL_CONFIG,
                    AUDIO_FORMAT,
                    bufferSize
                )
            }
        } else {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufferSize
            )
        }

        if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "AudioRecord 初始化失败")
            audioRecord?.release()
            audioRecord = null
            return
        }

        try {
            audioRecord?.startRecording()
            isRecording = true
        } catch (e: Exception) {
            Log.e(TAG, "启动录音失败: ${e.message}")
            return
        }

        recordingJob = scope.launch(Dispatchers.IO) {
            recordLoop()
        }
    }

    private suspend fun recordLoop() {
        val record = audioRecord ?: return
        val readBuffer = ByteArray(FRAME_BYTES)
        val chunkStream = ByteArrayOutputStream()
        val preRollFrames = ArrayDeque<ByteArray>(3)

        var hasVoiceInCurrentChunk = false
        var currentChunkDurationMs = 0L
        var consecutiveSilenceMs = 0L
        var zeroSignalFrames = 0
        var silenceHintShown = false

        val voiceThreshold = if (usingInternalPlaybackCapture) {
            INTERNAL_VOICE_RMS_THRESHOLD
        } else {
            MIC_VOICE_RMS_THRESHOLD
        }

        while (isRecording && record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
            var bytesRead = 0
            while (bytesRead < FRAME_BYTES && isRecording) {
                val read = record.read(readBuffer, bytesRead, FRAME_BYTES - bytesRead)
                if (read > 0) {
                    bytesRead += read
                } else if (read < 0) {
                    Log.e(TAG, "AudioRecord 读取异常: $read")
                    break
                }
            }

            if (bytesRead < FRAME_BYTES) continue

            // 若用户点击了暂停按钮，持续消耗底层音频缓冲但不累计切片、不发 API 请求
            if (isPaused) {
                if (currentChunkDurationMs > 0L || preRollFrames.isNotEmpty()) {
                    chunkStream.reset()
                    preRollFrames.clear()
                    hasVoiceInCurrentChunk = false
                    currentChunkDurationMs = 0L
                    consecutiveSilenceMs = 0L
                }
                zeroSignalFrames = 0
                continue
            }

            // 计算当前 100ms 帧的 RMS 音量
            val rms = calculateRms(readBuffer, bytesRead)

            // 系统内录全零信号诊断（用于识别「选择了单个应用未命中」「媒体音量为0」或「抖音/视频号等App硬禁内录」）
            if (usingInternalPlaybackCapture) {
                if (rms < 1.5) {
                    zeroSignalFrames++
                    if (zeroSignalFrames == 75 && !silenceHintShown) {
                        silenceHintShown = true
                        onInternalSilenceHint?.invoke(true)
                    }
                } else {
                    zeroSignalFrames = 0
                    if (silenceHintShown) {
                        silenceHintShown = false
                        onInternalSilenceHint?.invoke(false)
                    }
                }
            }

            val isVoice = rms >= voiceThreshold

            if (!hasVoiceInCurrentChunk) {
                if (!isVoice) {
                    if (preRollFrames.size >= 2) {
                        preRollFrames.removeFirst()
                    }
                    preRollFrames.addLast(readBuffer.copyOf(bytesRead))
                    continue
                } else {
                    while (preRollFrames.isNotEmpty()) {
                        val frame = preRollFrames.removeFirst()
                        chunkStream.write(frame)
                        currentChunkDurationMs += FRAME_MS
                    }
                    hasVoiceInCurrentChunk = true
                    consecutiveSilenceMs = 0L
                }
            }

            chunkStream.write(readBuffer, 0, bytesRead)
            currentChunkDurationMs += FRAME_MS

            if (isVoice) {
                consecutiveSilenceMs = 0L
            } else {
                consecutiveSilenceMs += FRAME_MS
            }

            // 断句规则校验
            val reachesMaxDuration = currentChunkDurationMs >= MAX_CHUNK_DURATION_MS
            val reachesSilenceSplit = hasVoiceInCurrentChunk &&
                    consecutiveSilenceMs >= SILENCE_SPLIT_DURATION_MS &&
                    currentChunkDurationMs >= MIN_SPEECH_DURATION_BEFORE_SILENCE_MS

            if (reachesMaxDuration || reachesSilenceSplit) {
                if (hasVoiceInCurrentChunk && currentChunkDurationMs >= MIN_CHUNK_DURATION_MS) {
                    val rawPcm = chunkStream.toByteArray()
                    val finalPcm = if (usingInternalPlaybackCapture) {
                        normalizeInternalPcmIfNeeded(rawPcm)
                    } else {
                        rawPcm
                    }
                    // 拼接 44 字节标准 WAV 头
                    val wavData = WavUtils.pcmToWav(
                        pcmData = finalPcm,
                        sampleRate = SAMPLE_RATE,
                        channels = 1,
                        bitsPerSample = 16
                    )
                    chunkChannel.trySend(wavData)
                }
                // 重置断句状态
                chunkStream.reset()
                preRollFrames.clear()
                hasVoiceInCurrentChunk = false
                currentChunkDurationMs = 0L
                consecutiveSilenceMs = 0L
            }
        }
    }

    /**
     * 国行系统（如小米澎湃/MIUI）内录数字流随系统媒体音量滑块衰减。
     * 自动将低音量数字内录线性放大至最佳识别电平，即使外放只开 1 格也能精准识别且零环境杂音。
     */
    private fun normalizeInternalPcmIfNeeded(pcm: ByteArray): ByteArray {
        if (pcm.size < 2) return pcm
        var maxAbs = 0
        var i = 0
        while (i + 1 < pcm.size) {
            val sample = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xFF)).toShort().toInt()
            val absVal = abs(sample)
            if (absVal > maxAbs) maxAbs = absVal
            i += 2
        }
        if (maxAbs < 20 || maxAbs >= 11000) return pcm

        val gain = (18000.0 / maxAbs).coerceAtMost(30.0)
        val out = ByteArray(pcm.size)
        i = 0
        while (i + 1 < pcm.size) {
            val sample = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xFF)).toShort().toInt()
            val boosted = (sample * gain).toInt().coerceIn(-32767, 32767)
            out[i] = (boosted and 0xFF).toByte()
            out[i + 1] = ((boosted shr 8) and 0xFF).toByte()
            i += 2
        }
        return out
    }

    private fun calculateRms(buffer: ByteArray, length: Int): Double {
        var sumSquares = 0.0
        val sampleCount = length / 2
        if (sampleCount == 0) return 0.0

        for (i in 0 until length step 2) {
            val sample = ((buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xFF)).toShort().toInt()
            sumSquares += sample.toDouble() * sample.toDouble()
        }
        return sqrt(sumSquares / sampleCount)
    }

    fun stop() {
        isRecording = false
        recordingJob?.cancel()
        recordingJob = null
        try {
            if (audioRecord?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                audioRecord?.stop()
            }
            audioRecord?.release()
        } catch (e: Exception) {
            Log.e(TAG, "释放 AudioRecord 异常: ${e.message}")
        } finally {
            audioRecord = null
            chunkChannel.close()
        }
    }
}
