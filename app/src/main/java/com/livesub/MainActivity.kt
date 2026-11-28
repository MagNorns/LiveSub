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
import com.livesub.service.CaptureService
import com.livesub.util.PreferencesHelper

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: PreferencesHelper

    // 屏幕录制 / 单应用投射授权 Launcher (Android 14+ 原生选择单个应用或整屏)
    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            startCaptureService(result.resultCode, result.data)
        } else {
            Toast.makeText(this, "未授予音频投射权限，无法内录", Toast.LENGTH_SHORT).show()
        }
    }

    // 基础运行时权限申请 Launcher (录音 + Android 13 通知)
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val recordAudioGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!recordAudioGranted) {
            Toast.makeText(this, "必须授予麦克风/录音权限才能捕获音频", Toast.LENGTH_LONG).show()
            return@registerForActivityResult
        }
        // 权限通过后继续下一步启动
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
        binding.etApiKey.setText(prefs.apiKey)
        binding.etBaseUrl.setText(prefs.baseUrl)
        binding.etModel.setText(prefs.model)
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

    private fun bindEvents() {
        // 保存配置监听
        binding.etApiKey.doAfterTextChanged { prefs.apiKey = it?.toString() ?: "" }
        binding.etBaseUrl.doAfterTextChanged { prefs.baseUrl = it?.toString() ?: "" }
        binding.etModel.doAfterTextChanged { prefs.model = it?.toString() ?: "" }
        binding.etPrompt.doAfterTextChanged { prefs.systemPrompt = it?.toString() ?: "" }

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

        // 主启停按钮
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
        if (prefs.apiKey.isBlank()) {
            Toast.makeText(this, "请先填写 DeepSeek API Key", Toast.LENGTH_SHORT).show()
            binding.etApiKey.requestFocus()
            return
        }

        // 1. 检查悬浮窗权限 (SYSTEM_ALERT_WINDOW)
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
            // 麦克风模式直接启动前台服务
            startCaptureService(0, null)
        } else {
            // 系统内录模式：调用无参 createScreenCaptureIntent() 保留 Android 14+ 原生选择
            Toast.makeText(this, "重要：请在随后的弹窗中选择【整个屏幕】", Toast.LENGTH_LONG).show()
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
