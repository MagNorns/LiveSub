package com.livesub.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioManager
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.livesub.MainActivity
import com.livesub.R
import com.livesub.audio.AudioChunker
import com.livesub.history.HistoryDatabaseHelper
import com.livesub.local.LocalModelCatalog
import com.livesub.local.LocalOfflineTranslator
import com.livesub.local.LocalSpeechRecognizer
import com.livesub.net.AiTranslationClient
import com.livesub.net.ApiProvider
import com.livesub.net.SubtitleResult
import com.livesub.overlay.FloatingOverlayManager
import com.livesub.util.PreferencesHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 录音、多模型/本地离线翻译、双语笔记保存与悬浮窗前台服务
 */
class CaptureService : Service() {

    companion object {
        private const val TAG = "CaptureService"
        const val NOTIFICATION_ID = 1001
        const val CHANNEL_ID = "livesub_capture_channel"

        const val ACTION_START = "com.livesub.action.START"
        const val ACTION_STOP = "com.livesub.action.STOP"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_DATA = "extra_data"

        @Volatile
        var isRunning = false
            private set
    }

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var dummyImageReader: ImageReader? = null
    private var audioChunker: AudioChunker? = null
    private var overlayManager: FloatingOverlayManager? = null
    private var aiClient: AiTranslationClient? = null
    private var localRecognizer: LocalSpeechRecognizer? = null
    private var localTranslator: LocalOfflineTranslator? = null
    private var hybridCloudClient: AiTranslationClient? = null
    private var historyDb: HistoryDatabaseHelper? = null
    private var currentSessionId: Long = -1L
    private var pipelineJob: Job? = null

    private var lastOriginalText: String? = null
    private var lastTranslatedText: String? = null
    private var targetLangCode: String = "zh"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        historyDb = HistoryDatabaseHelper(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == ACTION_STOP) {
            stopCaptureService()
            return START_NOT_STICKY
        }

        val prefs = PreferencesHelper(this)
        val useMic = prefs.useMic
        val isLocalMode = prefs.selectedProvider == ApiProvider.LOCAL_FREE
        targetLangCode = prefs.targetLanguage.resolveCode()

        // 步骤 1：严格先调用 startForeground
        val notification = buildNotification()
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (useMic) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
        } else {
            0
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, serviceType)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isRunning = true
        } catch (e: Exception) {
            Log.e(TAG, "startForeground 失败: ${e.message}", e)
            try {
                startForeground(NOTIFICATION_ID, notification)
                isRunning = true
            } catch (e2: Exception) {
                Log.e(TAG, "降级 startForeground 失败: ${e2.message}", e2)
                Toast.makeText(this, "前台服务启动失败: ${e2.message}", Toast.LENGTH_LONG).show()
                stopSelf()
                return START_NOT_STICKY
            }
        }

        // 步骤 2：若为系统内录，在 startForeground 之后获取 MediaProjection
        if (!useMic) {
            val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
            val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(EXTRA_DATA)
            }

            if (resultCode != 0 && resultData != null) {
                try {
                    releaseProjectionAnchor()
                    val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    mediaProjection = projectionManager.getMediaProjection(resultCode, resultData)

                    // Android 14+ 严格规范：必须先注册 Callback，再创建 VirtualDisplay
                    mediaProjection?.registerCallback(object : MediaProjection.Callback() {
                        override fun onStop() {
                            super.onStop()
                            Log.i(TAG, "MediaProjection 停止")
                            releaseProjectionAnchor()
                            serviceScope.launch(Dispatchers.Main) {
                                overlayManager?.showError("内录共享已结束（也可点右下角切为麦克风）")
                            }
                        }
                    }, Handler(Looper.getMainLooper()))

                    // 关键：挂载轻量 16x16 VirtualDisplay 激活小米澎湃 HyperOS 的 ContentRecordingSession（无论选整个屏幕或单个应用均需此步路由内录音频！）
                    val reader = ImageReader.newInstance(16, 16, PixelFormat.RGBA_8888, 2)
                    dummyImageReader = reader
                    virtualDisplay = mediaProjection?.createVirtualDisplay(
                        "LiveSubAudioAnchor",
                        16,
                        16,
                        resources.displayMetrics.densityDpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                        reader.surface,
                        null,
                        Handler(Looper.getMainLooper())
                    )
                } catch (e: Exception) {
                    Log.e(TAG, "getMediaProjection 异常: ${e.message}", e)
                }
            }
        }

        val en = prefs.isEnglishUi
        val engineHeaderName = if (isLocalMode) {
            val modelName = LocalModelCatalog.findById(prefs.selectedLocalModelId).name
            if (prefs.localHybridUseCloudTranslate) {
                "$modelName + ${prefs.hybridCloudProvider.label(en)}"
            } else {
                modelName
            }
        } else {
            "${prefs.selectedProvider.label(en)} (${prefs.getModel(prefs.selectedProvider)})"
        }

        // 创建本次双语历史笔记会话
        try {
            currentSessionId = historyDb?.createSession(engineHeaderName) ?: -1L
        } catch (e: Exception) {
            Log.e(TAG, "创建历史会话失败: ${e.message}", e)
        }

        // 初始化升级版悬浮窗（顶栏直接展示当前模型名称，右下角支持一键切内录/麦克风）
        try {
            overlayManager = FloatingOverlayManager(
                context = this,
                onCloseClicked = { stopCaptureService() },
                onPauseToggled = { paused ->
                    audioChunker?.isPaused = paused
                },
                onAudioSourceToggled = { switchMic ->
                    audioChunker?.setForceMic(switchMic)
                    overlayManager?.updateStatus(
                        if (en) {
                            if (switchMic) "Switched to Mic" else "Switched to System Audio"
                        } else {
                            if (switchMic) "已切换为麦克风收音" else "已切换为系统内录"
                        }
                    )
                }
            )
            overlayManager?.show(
                fontSizeSp = prefs.fontSizeSp,
                opacityPercent = prefs.opacityPercent,
                engineDisplayName = engineHeaderName,
                englishUi = en,
                initialUseMic = useMic || mediaProjection == null,
                canSwitchSource = mediaProjection != null
            )
        } catch (e: Exception) {
            Log.e(TAG, "初始化悬浮窗异常: ${e.message}", e)
        }

        // 初始化识别与翻译引擎
        if (isLocalMode) {
            val spec = LocalModelCatalog.findById(prefs.selectedLocalModelId)
            localRecognizer = LocalSpeechRecognizer(this, spec)
            localTranslator = LocalOfflineTranslator()
            if (prefs.localHybridUseCloudTranslate) {
                hybridCloudClient = AiTranslationClient.fromHybridSelection(prefs)
            }
        } else {
            aiClient = AiTranslationClient.fromPreferences(prefs)
        }

        // 初始化音频采集与断句器（自动获取设备原生输出采样率，适配小米澎湃 48kHz 双声道混音器）
        try {
            val audioMgr = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val nativeRate = audioMgr.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
                ?.toIntOrNull()
                ?.takeIf { it in listOf(44100, 48000, 96000) }
                ?: 48000

            audioChunker = AudioChunker(
                mediaProjection = mediaProjection,
                useMicInitially = useMic,
                nativeOutputSampleRate = nativeRate,
                onInternalSilenceHint = { isZeroSignal ->
                    if (isZeroSignal) {
                        overlayManager?.updateStatus(
                            if (en) "No internal audio (Raise vol or tap 🔊 SYS -> MIC)"
                            else "未收到内录声（请开一点音量，或点右下角切麦克风）"
                        )
                    } else {
                        overlayManager?.updateStatus(if (en) "Live" else "聆听中")
                    }
                }
            )
            audioChunker?.start(serviceScope)
        } catch (e: Exception) {
            Log.e(TAG, "启动音频采集失败: ${e.message}", e)
            overlayManager?.showError("音频采集失败: ${e.message}")
        }

        startPipeline(prefs.bilingual, isLocalMode)

        return START_NOT_STICKY
    }

    private fun startPipeline(isBilingual: Boolean, isLocalMode: Boolean) {
        val chunker = audioChunker ?: return
        val overlay = overlayManager ?: return

        pipelineJob = serviceScope.launch(Dispatchers.IO) {
            val en = PreferencesHelper(this@CaptureService).isEnglishUi
            if (isLocalMode) {
                overlay.updateStatus(if (en) "Loading model..." else "加载模型中...")
                val initRes = localRecognizer?.init()
                if (initRes != null && initRes.isFailure) {
                    overlay.showError("Model error: ${initRes.exceptionOrNull()?.message}")
                    return@launch
                }
                overlay.updateStatus(if (en) "Live" else "聆听中")
            }

            for (wavBytes in chunker.chunkChannel) {
                if (chunker.isPaused) continue

                overlay.updateStatus(if (en) "Recognizing..." else "识别中...")
                val result: Result<SubtitleResult?> = try {
                    if (isLocalMode) {
                        processLocally(wavBytes, overlay)
                    } else {
                        val client = aiClient ?: continue
                        client.processAudioChunk(
                            wavBytes = wavBytes,
                            previousOriginal = lastOriginalText,
                            previousTranslated = lastTranslatedText
                        )
                    }
                } catch (t: Throwable) {
                    Result.failure(RuntimeException(t.message ?: t.javaClass.simpleName, t))
                }

                val subtitle = result.getOrElse { err ->
                    overlay.showError(err.message ?: "请求异常")
                    null
                } ?: continue

                if (subtitle.translated.isNotBlank()) {
                    overlay.updateSubtitle(
                        currentText = subtitle.translated,
                        isBilingual = isBilingual,
                        originalText = subtitle.original
                    )

                    try {
                        if (currentSessionId > 0L) {
                            historyDb?.addEntry(currentSessionId, subtitle.original, subtitle.translated)
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "写入历史笔记失败: ${e.message}")
                    }

                    lastOriginalText = subtitle.original
                    lastTranslatedText = subtitle.translated
                }
            }
        }
    }

    private suspend fun processLocally(
        wavBytes: ByteArray,
        overlay: FloatingOverlayManager
    ): Result<SubtitleResult?> {
        val recognizer = localRecognizer ?: return Result.failure(IllegalStateException("本地识别引擎未就绪"))
        val asrRes = recognizer.transcribeWav(wavBytes)
        val original = asrRes.getOrElse { return Result.failure(it) }.trim()
        if (original.isBlank()) return Result.success(null)

        val translatedRes = if (hybridCloudClient != null) {
            overlay.updateStatus("云端润色中...")
            hybridCloudClient!!.translateTextOnly(original, lastOriginalText, lastTranslatedText)
        } else {
            val translator = localTranslator ?: return Result.success(SubtitleResult(original, original))
            translator.translate(original, targetLangCode) { status ->
                overlay.updateStatus(status)
            }
        }

        val translated = translatedRes.getOrElse { return Result.failure(it) }.trim()
        return if (translated.isBlank()) {
            Result.success(null)
        } else {
            Result.success(SubtitleResult(original = original, translated = translated))
        }
    }

    private fun stopCaptureService() {
        isRunning = false
        pipelineJob?.cancel()
        pipelineJob = null

        audioChunker?.stop()
        audioChunker = null

        localRecognizer?.release()
        localRecognizer = null

        localTranslator?.close()
        localTranslator = null
        hybridCloudClient = null

        overlayManager?.hide()
        overlayManager = null

        try {
            historyDb?.deleteEmptySessions()
        } catch (_: Exception) {
        }

        releaseProjectionAnchor()

        try {
            mediaProjection?.stop()
        } catch (e: Exception) {
            Log.e(TAG, "停止 MediaProjection 异常: ${e.message}")
        }
        mediaProjection = null

        serviceScope.cancel()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    private fun releaseProjectionAnchor() {
        try {
            virtualDisplay?.release()
        } catch (_: Exception) {
        }
        virtualDisplay = null

        try {
            dummyImageReader?.close()
        } catch (_: Exception) {
        }
        dummyImageReader = null
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, CaptureService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val mainIntent = Intent(this, MainActivity::class.java)
        val mainPendingIntent = PendingIntent.getActivity(
            this,
            0,
            mainIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.service_running))
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentIntent(mainPendingIntent)
            .addAction(
                R.drawable.ic_close,
                getString(R.string.stop_service),
                stopPendingIntent
            )
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.channel_desc)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        stopCaptureService()
        super.onDestroy()
    }
}
