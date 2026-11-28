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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

/**
 * 音频采集与省费断句切片器
 * 16000Hz, 单声道, 16-bit PCM
 * 支持：系统内录 (AudioPlaybackCapture) 与 麦克风收音
 */
class AudioChunker(
    private val mediaProjection: MediaProjection? = null,
    private val useMic: Boolean = false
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

        // RMS 有效人声判定阈值（适配低音量内录与远场人声）
        private const val VOICE_RMS_THRESHOLD = 250.0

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
    var isPaused = false

    @SuppressLint("MissingPermission")
    fun start(scope: CoroutineScope) {
        if (isRecording) return

        val minBufSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        val bufferSize = (minBufSize * 2).coerceAtLeast(FRAME_BYTES * 4)

        audioRecord = if (!useMic && mediaProjection != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val captureConfig = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .build()

                val audioFormat = AudioFormat.Builder()
                    .setEncoding(AUDIO_FORMAT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(CHANNEL_CONFIG)
                    .build()

                AudioRecord.Builder()
                    .setAudioPlaybackCaptureConfig(captureConfig)
                    .setAudioFormat(audioFormat)
                    .setBufferSizeInBytes(bufferSize)
                    .build()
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
                continue
            }

            // 计算当前 100ms 帧的 RMS 音量
            val rms = calculateRms(readBuffer, bytesRead)
            val isVoice = rms >= VOICE_RMS_THRESHOLD

            if (!hasVoiceInCurrentChunk) {
                if (!isVoice) {
                    // 尚未开口时仅保留最近 200ms (2 帧) 预卷缓冲，避免静音耗尽 5s 时长导致刚开口就被截断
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
                    val pcmBytes = chunkStream.toByteArray()
                    // 拼接 44 字节标准 WAV 头
                    val wavData = WavUtils.pcmToWav(
                        pcmData = pcmBytes,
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

    private fun calculateRms(buffer: ByteArray, length: Int): Double {
        var sumSquares = 0.0
        val sampleCount = length / 2
        if (sampleCount == 0) return 0.0

        for (i in 0 until length step 2) {
            val sample = (buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xFF)
            sumSquares += (sample * sample).toDouble()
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
