package com.livesub

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import com.livesub.databinding.ActivityMainBinding
import com.livesub.history.HistoryListActivity
import com.livesub.net.ApiProvider
import com.livesub.service.CaptureService
import com.livesub.util.PreferencesHelper

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: PreferencesHelper
    private var isUpdatingProviderUi = false

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            startCaptureService(result.resultCode, result.data)
        } else {
            Toast.makeText(this, "未授予音频投射权限，无法内录", Toast.LENGTH_SHORT).show()
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val recordAudioGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!recordAudioGranted) {
            Toast.makeText(this, "必须授予麦克风/录音权限才能捕获音频", Toast.LENGTH_LONG).show()
            return@registerForActivityResult
        }
        proceedWithStartup()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PreferencesHelper(this)

        initViews()
        bindEvents()
    }

    override fun onResume() {
        super.onResume()
        updateButtonStatus()
    }

    private fun initViews() {
        selectProviderChip(prefs.selectedProvider)
        refreshProviderFields(prefs.selectedProvider)
        binding.etPrompt.setText(prefs.systemPrompt)

        if (prefs.useMic) {
            binding.rbMicAudio.isChecked = true
        } else {
            binding.rbInternalAudio.isChecked = true
        }

        if (prefs.bilingual) {
            binding.rbBilingual.isChecked = true
        } else {
            binding.rbOnlyChinese.isChecked = true
        }

        binding.sliderFontSize.value = prefs.fontSizeSp.toFloat()
        binding.tvFontSizeValue.text = "${prefs.fontSizeSp} sp"

        binding.sliderOpacity.value = prefs.opacityPercent.toFloat()
        binding.tvOpacityValue.text = "${prefs.opacityPercent} %"
    }

    private fun selectProviderChip(provider: ApiProvider) {
        val chipId = when (provider) {
            ApiProvider.DEEPSEEK -> R.id.chipDeepSeek
            ApiProvider.OPENAI -> R.id.chipOpenAi
            ApiProvider.GEMINI -> R.id.chipGemini
            ApiProvider.CLAUDE -> R.id.chipClaude
            ApiProvider.CUSTOM -> R.id.chipCustom
        }
        binding.chipGroupProvider.check(chipId)
    }

    private fun refreshProviderFields(provider: ApiProvider) {
        isUpdatingProviderUi = true
        binding.tvProviderHint.text = provider.description
        binding.tilApiKey.hint = "${provider.displayName} API Key"
        binding.etApiKey.setText(prefs.getApiKey(provider))
        binding.etBaseUrl.setText(prefs.getBaseUrl(provider))
        binding.etModel.setText(prefs.getModel(provider))
        isUpdatingProviderUi = false
    }

    private fun bindEvents() {
        // 打开历史笔记页
        binding.btnHistory.setOnClickListener {
            startActivity(Intent(this, HistoryListActivity::class.java))
        }

        // 切换模型厂商
        binding.chipGroupProvider.setOnCheckedStateChangeListener { _, checkedIds ->
            val checkedId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val provider = when (checkedId) {
                R.id.chipDeepSeek -> ApiProvider.DEEPSEEK
                R.id.chipOpenAi -> ApiProvider.OPENAI
                R.id.chipGemini -> ApiProvider.GEMINI
                R.id.chipClaude -> ApiProvider.CLAUDE
                R.id.chipCustom -> ApiProvider.CUSTOM
                else -> ApiProvider.DEEPSEEK
            }
            if (prefs.selectedProvider != provider) {
                prefs.selectedProvider = provider
                refreshProviderFields(provider)
            }
        }

        // 各厂商独立保存配置
        binding.etApiKey.doAfterTextChanged {
            if (!isUpdatingProviderUi) prefs.apiKey = it?.toString() ?: ""
        }
        binding.etBaseUrl.doAfterTextChanged {
            if (!isUpdatingProviderUi) prefs.baseUrl = it?.toString() ?: ""
        }
        binding.etModel.doAfterTextChanged {
            if (!isUpdatingProviderUi) prefs.model = it?.toString() ?: ""
        }
        binding.etPrompt.doAfterTextChanged {
            prefs.systemPrompt = it?.toString() ?: ""
        }

        binding.rgAudioSource.setOnCheckedChangeListener { _, checkedId ->
            prefs.useMic = (checkedId == R.id.rbMicAudio)
        }

        binding.rgSubtitleMode.setOnCheckedChangeListener { _, checkedId ->
            prefs.bilingual = (checkedId == R.id.rbBilingual)
        }

        binding.sliderFontSize.addOnChangeListener { _, value, _ ->
            val size = value.toInt()
            prefs.fontSizeSp = size
            binding.tvFontSizeValue.text = "$size sp"
        }

        binding.sliderOpacity.addOnChangeListener { _, value, _ ->
            val opacity = value.toInt()
            prefs.opacityPercent = opacity
            binding.tvOpacityValue.text = "$opacity %"
        }

        binding.btnToggleService.setOnClickListener {
            if (CaptureService.isRunning) {
                stopCaptureService()
            } else {
                startWorkflow()
            }
        }
    }

    private fun updateButtonStatus() {
        if (CaptureService.isRunning) {
            binding.btnToggleService.text = "停止悬浮翻译"
            binding.btnToggleService.setBackgroundColor(ContextCompat.getColor(this, R.color.error_red))
        } else {
            binding.btnToggleService.text = "启动悬浮翻译"
            binding.btnToggleService.setBackgroundColor(ContextCompat.getColor(this, R.color.accent_blue))
        }
    }

    private fun startWorkflow() {
        val provider = prefs.selectedProvider
        if (prefs.apiKey.isBlank()) {
            Toast.makeText(this, "请先填写 ${provider.displayName} API Key", Toast.LENGTH_SHORT).show()
            binding.etApiKey.requestFocus()
            return
        }

        if (provider == ApiProvider.CLAUDE &&
            prefs.getApiKey(ApiProvider.DEEPSEEK).isBlank() &&
            prefs.getApiKey(ApiProvider.OPENAI).isBlank()
        ) {
            Toast.makeText(
                this,
                "Claude 需借用 DeepSeek 或 ChatGPT 的 Key 进行语音识别，请先切换填写其中一个",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        // 1. 检查悬浮窗权限
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "请授予悬浮窗权限以展示实时字幕", Toast.LENGTH_LONG).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
            return
        }

        // 2. 检查录音与通知权限
        val neededPermissions = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            neededPermissions.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            neededPermissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (neededPermissions.isNotEmpty()) {
            permissionLauncher.launch(neededPermissions.toTypedArray())
            return
        }

        proceedWithStartup()
    }

    private fun proceedWithStartup() {
        if (prefs.useMic) {
            startCaptureService(0, null)
        } else {
            Toast.makeText(this, "提示：请在弹窗中选择【整个屏幕】或目标直播应用", Toast.LENGTH_LONG).show()
            val mediaProjectionManager =
                getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projectionLauncher.launch(mediaProjectionManager.createScreenCaptureIntent())
        }
    }

    private fun startCaptureService(resultCode: Int, data: Intent?) {
        val serviceIntent = Intent(this, CaptureService::class.java).apply {
            action = CaptureService.ACTION_START
            if (resultCode != 0 && data != null) {
                putExtra(CaptureService.EXTRA_RESULT_CODE, resultCode)
                putExtra(CaptureService.EXTRA_DATA, data)
            }
        }
        ContextCompat.startForegroundService(this, serviceIntent)
        binding.root.postDelayed({ updateButtonStatus() }, 300)
    }

    private fun stopCaptureService() {
        val serviceIntent = Intent(this, CaptureService::class.java).apply {
            action = CaptureService.ACTION_STOP
        }
        startService(serviceIntent)
        binding.root.postDelayed({ updateButtonStatus() }, 300)
    }
}
