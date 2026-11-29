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
 *
 * 针对小米澎湃 HyperOS / MIUI 专项兼容：
 * - 系统内录采用硬件混音器原生 48000Hz（或设备原生采样率）+ 双声道 STEREO 抓取，再在应用层下混重采样为 16000Hz 单声道，彻底解决小米 r_submix 在 16kHz 单声道下吐全 0 静音问题。
 * - 支持运行中无缝热切换「内录 ⇄ 麦克风」。
 */
class AudioChunker(
    private val mediaProjection: MediaProjection? = null,
    useMicInitially: Boolean = false,
    private val nativeOutputSampleRate: Int = 48000,
    private val onInternalSilenceHint: ((Boolean) -> Unit)? = null
) {

    companion object {
        private const val TAG = "AudioChunker"
        const val SAMPLE_RATE = 16000
        const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        // 输出统一为 100ms @ 16000Hz 单声道 16-bit = 1600 samples = 3200 bytes
        private const val FRAME_MS = 100
        private const val BYTES_PER_SAMPLE = 2
        private const val FRAME_BYTES = (SAMPLE_RATE * FRAME_MS / 1000) * BYTES_PER_SAMPLE

        private const val MIC_VOICE_RMS_THRESHOLD = 250.0
        private const val INTERNAL_VOICE_RMS_THRESHOLD = 14.0

        private const val MIN_CHUNK_DURATION_MS = 800L
        private const val SILENCE_SPLIT_DURATION_MS = 600L
        private const val MIN_SPEECH_DURATION_BEFORE_SILENCE_MS = 1500L
        private const val MAX_CHUNK_DURATION_MS = 5000L
    }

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
    private var activeSampleRate = SAMPLE_RATE
    @Volatile
    private var activeChannels = 1
    @Volatile
    private var requestedUseMic = useMicInitially
    @Volatile
    private var currentUseMic = useMicInitially
    @Volatile
    var isPaused = false

    fun setForceMic(useMicNow: Boolean) {
        requestedUseMic = if (mediaProjection == null) true else useMicNow
    }

    @SuppressLint("MissingPermission")
    private fun openAudioRecord(wantMic: Boolean): AudioRecord? {
        usingInternalPlaybackCapture = false
        activeSampleRate = SAMPLE_RATE
        activeChannels = 1

        if (!wantMic && mediaProjection != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val captureConfig = try {
                AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()
            } catch (e: Exception) {
                Log.e(TAG, "构建 AudioPlaybackCaptureConfiguration 失败: ${e.message}")
                null
            }

            if (captureConfig != null) {
                // 优先尝试设备原生混音器格式（48kHz/原生采样率 + 双声道 STEREO，对齐 scrcpy 兼容小米澎湃/MIUI），再兜底 16kHz 单声道
                val candidateFormats = listOf(
                    Pair(nativeOutputSampleRate, AudioFormat.CHANNEL_IN_STEREO),
                    Pair(48000, AudioFormat.CHANNEL_IN_STEREO),
                    Pair(44100, AudioFormat.CHANNEL_IN_STEREO),
                    Pair(16000, AudioFormat.CHANNEL_IN_MONO)
                ).distinct()

                for ((rate, chMask) in candidateFormats) {
                    try {
                        val chCount = if (chMask == AudioFormat.CHANNEL_IN_STEREO) 2 else 1
                        val rawFrameBytes = (rate * FRAME_MS / 1000) * chCount * BYTES_PER_SAMPLE
                        val minBuf = AudioRecord.getMinBufferSize(rate, chMask, AUDIO_FORMAT)
                        val bufSize = (minBuf * 2).coerceAtLeast(rawFrameBytes * 4)

                        val fmt = AudioFormat.Builder()
                            .setEncoding(AUDIO_FORMAT)
                            .setSampleRate(rate)
                            .setChannelMask(chMask)
                            .build()

                        val rec = AudioRecord.Builder()
                            .setAudioPlaybackCaptureConfig(captureConfig)
                            .setAudioFormat(fmt)
                            .setBufferSizeInBytes(bufSize)
                            .build()

                        if (rec.state == AudioRecord.STATE_INITIALIZED) {
                            rec.startRecording()
                            if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                                usingInternalPlaybackCapture = true
                                activeSampleRate = rate
                                activeChannels = chCount
                                Log.i(TAG, "系统内录启动成功: ${rate}Hz, channels=$chCount")
                                return rec
                            }
                        }
                        rec.release()
                    } catch (e: Exception) {
                        Log.w(TAG, "尝试内录格式 ${rate}Hz 失败: ${e.message}")
                    }
                }
            }
        }

        // 麦克风模式（或内录初始化失败降级）
        return try {
            val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
            val bufSize = (minBuf * 2).coerceAtLeast(FRAME_BYTES * 4)
            val rec = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufSize
            )
            if (rec.state == AudioRecord.STATE_INITIALIZED) {
                rec.startRecording()
                activeSampleRate = SAMPLE_RATE
                activeChannels = 1
                rec
            } else {
                rec.release()
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "麦克风初始化失败: ${e.message}")
            null
        }
    }

    fun start(scope: CoroutineScope) {
        if (isRecording) return
        currentUseMic = requestedUseMic
        val initialRec = openAudioRecord(currentUseMic) ?: return
        audioRecord = initialRec
        isRecording = true

        recordingJob = scope.launch(Dispatchers.IO) {
            recordLoop()
        }
    }

    private suspend fun recordLoop() {
        val mono16kBuffer = ByteArray(FRAME_BYTES)
        var rawReadBuffer = ByteArray((activeSampleRate * FRAME_MS / 1000) * activeChannels * BYTES_PER_SAMPLE)
        val chunkStream = ByteArrayOutputStream()
        val preRollFrames = ArrayDeque<ByteArray>(3)

        var hasVoiceInCurrentChunk = false
        var currentChunkDurationMs = 0L
        var consecutiveSilenceMs = 0L
        var zeroSignalFrames = 0
        var silenceHintShown = false

        while (isRecording) {
            // 检查是否需要在运行中热切换「内录 ⇄ 麦克风」
            if (requestedUseMic != currentUseMic) {
                val targetMic = requestedUseMic
                releaseCurrentRecordQuietly()
                chunkStream.reset()
                preRollFrames.clear()
                hasVoiceInCurrentChunk = false
                currentChunkDurationMs = 0L
                consecutiveSilenceMs = 0L
                zeroSignalFrames = 0
                if (silenceHintShown) {
                    silenceHintShown = false
                    onInternalSilenceHint?.invoke(false)
                }

                val newRec = openAudioRecord(targetMic)
                if (newRec == null) {
                    Log.e(TAG, "热切换音源失败")
                    break
                }
                audioRecord = newRec
                currentUseMic = targetMic
                rawReadBuffer = ByteArray((activeSampleRate * FRAME_MS / 1000) * activeChannels * BYTES_PER_SAMPLE)
            }

            val record = audioRecord ?: break
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) break

            val expectedRawBytes = (activeSampleRate * FRAME_MS / 1000) * activeChannels * BYTES_PER_SAMPLE
            if (rawReadBuffer.size != expectedRawBytes) {
                rawReadBuffer = ByteArray(expectedRawBytes)
            }

            var bytesRead = 0
            while (bytesRead < expectedRawBytes && isRecording && requestedUseMic == currentUseMic) {
                val read = record.read(rawReadBuffer, bytesRead, expectedRawBytes - bytesRead)
                if (read > 0) {
                    bytesRead += read
                } else if (read < 0) {
                    Log.e(TAG, "AudioRecord 读取异常: $read")
                    break
                }
            }

            if (bytesRead < expectedRawBytes) continue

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

            // 将设备原生采样率/双声道下混重采样为标准 16000Hz 单声道 3200 字节帧
            if (activeSampleRate == SAMPLE_RATE && activeChannels == 1) {
                System.arraycopy(rawReadBuffer, 0, mono16kBuffer, 0, FRAME_BYTES)
            } else {
                convertRawTo16kMono(rawReadBuffer, activeSampleRate, activeChannels, mono16kBuffer)
            }

            val rms = calculateRms(mono16kBuffer, FRAME_BYTES)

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

            val voiceThreshold = if (usingInternalPlaybackCapture) {
                INTERNAL_VOICE_RMS_THRESHOLD
            } else {
                MIC_VOICE_RMS_THRESHOLD
            }
            val isVoice = rms >= voiceThreshold

            if (!hasVoiceInCurrentChunk) {
                if (!isVoice) {
                    if (preRollFrames.size >= 2) {
                        preRollFrames.removeFirst()
                    }
                    preRollFrames.addLast(mono16kBuffer.copyOf(FRAME_BYTES))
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

            chunkStream.write(mono16kBuffer, 0, FRAME_BYTES)
            currentChunkDurationMs += FRAME_MS

            if (isVoice) {
                consecutiveSilenceMs = 0L
            } else {
                consecutiveSilenceMs += FRAME_MS
            }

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
                    val wavData = WavUtils.pcmToWav(
                        pcmData = finalPcm,
                        sampleRate = SAMPLE_RATE,
                        channels = 1,
                        bitsPerSample = 16
                    )
                    chunkChannel.trySend(wavData)
                }
                chunkStream.reset()
                preRollFrames.clear()
                hasVoiceInCurrentChunk = false
                currentChunkDurationMs = 0L
                consecutiveSilenceMs = 0L
            }
        }
    }

    /**
     * 将任意原生采样率（如 48000Hz / 44100Hz）单/双声道 100ms 帧下混并抗混叠重采样为 16000Hz 单声道（1600 采样点）
     */
    private fun convertRawTo16kMono(
        src: ByteArray,
        inSampleRate: Int,
        inChannels: Int,
        dst16kMono: ByteArray
    ) {
        val inFrames = (inSampleRate * FRAME_MS) / 1000
        val outFrames = (SAMPLE_RATE * FRAME_MS) / 1000 // 1600
        val frameStrideBytes = inChannels * 2

        for (outIdx in 0 until outFrames) {
            val startFrame = (outIdx * inFrames) / outFrames
            val endFrame = (((outIdx + 1) * inFrames) / outFrames).coerceAtLeast(startFrame + 1)
            var sum = 0L
            var count = 0
            var f = startFrame
            while (f < endFrame && (f * frameStrideBytes + frameStrideBytes) <= src.size) {
                val base = f * frameStrideBytes
                val left = ((src[base + 1].toInt() shl 8) or (src[base].toInt() and 0xFF)).toShort().toInt()
                if (inChannels >= 2) {
                    val right = ((src[base + 3].toInt() shl 8) or (src[base + 2].toInt() and 0xFF)).toShort().toInt()
                    sum += (left + right)
                    count += 2
                } else {
                    sum += left
                    count += 1
                }
                f++
            }
            val avg = if (count > 0) (sum / count).toInt().coerceIn(-32768, 32767) else 0
            val dstOff = outIdx * 2
            dst16kMono[dstOff] = (avg and 0xFF).toByte()
            dst16kMono[dstOff + 1] = ((avg shr 8) and 0xFF).toByte()
        }
    }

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

    private fun releaseCurrentRecordQuietly() {
        try {
            if (audioRecord?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                audioRecord?.stop()
            }
            audioRecord?.release()
        } catch (_: Exception) {
        } finally {
            audioRecord = null
        }
    }

    fun stop() {
        isRecording = false
        recordingJob?.cancel()
        recordingJob = null
        releaseCurrentRecordQuietly()
        chunkChannel.close()
    }
}
