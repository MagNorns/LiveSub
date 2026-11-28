package com.livesub

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import com.livesub.databinding.ActivityMainBinding
import com.livesub.databinding.ItemLocalModelCardBinding
import com.livesub.history.HistoryListActivity
import com.livesub.local.LocalModelCatalog
import com.livesub.local.LocalModelManager
import com.livesub.local.LocalModelSpec
import com.livesub.net.AiTranslationClient
import com.livesub.net.ApiProvider
import com.livesub.service.CaptureService
import com.livesub.util.PreferencesHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: PreferencesHelper
    private lateinit var localModelManager: LocalModelManager
    private val uiScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var isUpdatingProviderUi = false
    private val downloadingModels = mutableSetOf<String>()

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
        localModelManager = LocalModelManager(this)

        initViews()
        bindEvents()
    }

    override fun onResume() {
        super.onResume()
        updateButtonStatus()
    }

    override fun onDestroy() {
        uiScope.cancel()
        super.onDestroy()
    }

    private fun initViews() {
        selectProviderChip(prefs.selectedProvider)
        refreshProviderFields(prefs.selectedProvider)
        binding.etPrompt.setText(prefs.systemPrompt)
        binding.switchHybridCloud.isChecked = prefs.localHybridUseCloudTranslate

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
            ApiProvider.LOCAL_FREE -> R.id.chipLocalFree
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

        if (provider == ApiProvider.LOCAL_FREE) {
            binding.layoutCloudConfig.visibility = View.GONE
            binding.layoutLocalConfig.visibility = View.VISIBLE
            renderLocalModelCards()
        } else {
            binding.layoutCloudConfig.visibility = View.VISIBLE
            binding.layoutLocalConfig.visibility = View.GONE
            binding.tilApiKey.hint = "${provider.displayName} API Key"
            binding.etApiKey.setText(prefs.getApiKey(provider))
            binding.etBaseUrl.setText(prefs.getBaseUrl(provider))
            binding.etModel.setText(prefs.getModel(provider))
        }
        isUpdatingProviderUi = false
    }

    private fun renderLocalModelCards() {
        val container = binding.llLocalModelCards
        container.removeAllViews()

        val selectedId = prefs.selectedLocalModelId
        val inflater = LayoutInflater.from(this)

        for (spec in LocalModelCatalog.models) {
            val cardBinding = ItemLocalModelCardBinding.inflate(inflater, container, false)
            bindModelCard(cardBinding, spec, selectedId)
            container.addView(cardBinding.root)
        }
    }

    private fun bindModelCard(
        card: ItemLocalModelCardBinding,
        spec: LocalModelSpec,
        selectedId: String
    ) {
        val isDownloaded = localModelManager.isDownloaded(spec)
        val isSelected = isDownloaded && spec.id == selectedId
        val isDownloading = downloadingModels.contains(spec.id)

        card.cardModelRoot.setBackgroundResource(
            if (isSelected) R.drawable.bg_apple_card_selected else R.drawable.bg_apple_card
        )

        card.tvModelName.text = spec.name
        card.tvModelVendor.text = spec.vendor
        card.tvModelSize.text = spec.sizeLabel
        card.tvModelRam.text = spec.ramLabel
        card.tvModelLanguages.text = spec.languages
        card.tvModelDesc.text = spec.description

        // 苹果风柔和彩色角标
        card.tvModelBadge.text = spec.badge
        card.tvModelBadge.setTextColor(Color.parseColor(spec.badgeTextHex))
        val badgeDrawable = GradientDrawable().apply {
            cornerRadius = 8f * resources.displayMetrics.density
            setColor(Color.parseColor(spec.badgeBgHex))
        }
        card.tvModelBadge.background = badgeDrawable

        when {
            isDownloading -> {
                card.layoutProgress.visibility = View.VISIBLE
                card.btnModelAction.isEnabled = false
                card.btnModelAction.text = "下载中..."
                card.btnDeleteModel.visibility = View.GONE
            }
            isSelected -> {
                card.layoutProgress.visibility = View.GONE
                card.btnModelAction.isEnabled = false
                card.btnModelAction.text = "✓ 当前使用中"
                card.btnModelAction.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#E8F3FF"))
                card.btnModelAction.setTextColor(Color.parseColor("#007AFF"))
                card.btnDeleteModel.visibility = View.VISIBLE
            }
            isDownloaded -> {
                card.layoutProgress.visibility = View.GONE
                card.btnModelAction.isEnabled = true
                card.btnModelAction.text = "使用此模型"
                card.btnModelAction.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#F2F2F7"))
                card.btnModelAction.setTextColor(Color.parseColor("#1C1C1E"))
                card.btnDeleteModel.visibility = View.VISIBLE
            }
            else -> {
                card.layoutProgress.visibility = View.GONE
                card.btnModelAction.isEnabled = true
                card.btnModelAction.text = "下载模型 (${spec.sizeLabel})"
                card.btnModelAction.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#007AFF"))
                card.btnModelAction.setTextColor(Color.WHITE)
                card.btnDeleteModel.visibility = View.GONE
            }
        }

        card.btnModelAction.setOnClickListener {
            if (isDownloaded) {
                prefs.selectedLocalModelId = spec.id
                renderLocalModelCards()
                Toast.makeText(this, "已切换为 ${spec.name}", Toast.LENGTH_SHORT).show()
            } else {
                startModelDownload(card, spec)
            }
        }

        card.btnDeleteModel.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("删除本地模型？")
                .setMessage("删除「${spec.name}」可释放约 ${spec.sizeLabel} 手机空间，随时可重新下载。")
                .setPositiveButton("删除") { _, _ ->
                    localModelManager.deleteModel(spec)
                    renderLocalModelCards()
                }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    private fun startModelDownload(card: ItemLocalModelCardBinding, spec: LocalModelSpec) {
        if (downloadingModels.contains(spec.id)) return
        downloadingModels.add(spec.id)
        card.layoutProgress.visibility = View.VISIBLE
        card.progressDownload.progress = 0
        card.tvProgressStatus.text = "正在连接镜像源..."
        card.btnModelAction.isEnabled = false
        card.btnModelAction.text = "下载中..."

        uiScope.launch {
            val result = localModelManager.downloadModel(spec) { percent, statusText ->
                runOnUiThread {
                    card.progressDownload.progress = percent
                    card.tvProgressStatus.text = statusText
                }
            }
            downloadingModels.remove(spec.id)
            result.onSuccess {
                prefs.selectedLocalModelId = spec.id
                Toast.makeText(this@MainActivity, "${spec.name} 下载完成并已启用！", Toast.LENGTH_SHORT).show()
                renderLocalModelCards()
            }.onFailure { err ->
                Toast.makeText(this@MainActivity, "下载失败: ${err.message}", Toast.LENGTH_LONG).show()
                renderLocalModelCards()
            }
        }
    }

    private fun bindEvents() {
        binding.btnHistory.setOnClickListener {
            startActivity(Intent(this, HistoryListActivity::class.java))
        }

        binding.chipGroupProvider.setOnCheckedStateChangeListener { _, checkedIds ->
            val checkedId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val provider = when (checkedId) {
                R.id.chipDeepSeek -> ApiProvider.DEEPSEEK
                R.id.chipLocalFree -> ApiProvider.LOCAL_FREE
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

        binding.switchHybridCloud.setOnCheckedChangeListener { _, isChecked ->
            prefs.localHybridUseCloudTranslate = isChecked
        }

        binding.etApiKey.doAfterTextChanged {
            if (!isUpdatingProviderUi && prefs.selectedProvider != ApiProvider.LOCAL_FREE) {
                prefs.apiKey = it?.toString() ?: ""
            }
        }
        binding.etBaseUrl.doAfterTextChanged {
            if (!isUpdatingProviderUi && prefs.selectedProvider != ApiProvider.LOCAL_FREE) {
                prefs.baseUrl = it?.toString() ?: ""
            }
        }
        binding.etModel.doAfterTextChanged {
            if (!isUpdatingProviderUi && prefs.selectedProvider != ApiProvider.LOCAL_FREE) {
                prefs.model = it?.toString() ?: ""
            }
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
        if (provider == ApiProvider.LOCAL_FREE) {
            val selectedModel = LocalModelCatalog.findById(prefs.selectedLocalModelId)
            if (!localModelManager.isDownloaded(selectedModel)) {
                Toast.makeText(this, "请先在上方卡片下载一个本地语音模型", Toast.LENGTH_LONG).show()
                return
            }
            if (prefs.localHybridUseCloudTranslate && AiTranslationClient.fromAnyConfiguredCloud(prefs) == null) {
                Toast.makeText(
                    this,
                    "已开启混合润色模式，请先在任意云端厂商填写 API Key，或关闭该开关使用纯离线翻译",
                    Toast.LENGTH_LONG
                ).show()
                return
            }
        } else {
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
