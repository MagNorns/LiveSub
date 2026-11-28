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
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.livesub.databinding.ActivityMainBinding
import com.livesub.databinding.ItemHistorySessionBinding
import com.livesub.databinding.ItemLocalModelCardBinding
import com.livesub.history.HistoryDatabaseHelper
import com.livesub.history.HistoryDetailActivity
import com.livesub.history.TranscriptSession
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: PreferencesHelper
    private lateinit var localModelManager: LocalModelManager
    private lateinit var historyDb: HistoryDatabaseHelper
    private val uiScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private var isUpdatingProviderUi = false
    private val downloadingModels = mutableSetOf<String>()

    private val embeddedSessions = mutableListOf<TranscriptSession>()
    private lateinit var notesAdapter: EmbeddedSessionAdapter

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
        historyDb = HistoryDatabaseHelper(this)

        setupNotesList()
        initViews()
        bindEvents()
    }

    override fun onResume() {
        super.onResume()
        updateHeroAndButtonStatus()
        loadEmbeddedNotes()
    }

    override fun onDestroy() {
        uiScope.cancel()
        super.onDestroy()
    }

    private fun setupNotesList() {
        notesAdapter = EmbeddedSessionAdapter(
            items = embeddedSessions,
            onClick = { session ->
                val intent = Intent(this, HistoryDetailActivity::class.java).apply {
                    putExtra(HistoryDetailActivity.EXTRA_SESSION_ID, session.id)
                }
                startActivity(intent)
            },
            onDelete = { session ->
                AlertDialog.Builder(this)
                    .setTitle("删除这条笔记？")
                    .setMessage("删除后「${session.title}」的双语记录将无法恢复。")
                    .setPositiveButton("删除") { _, _ ->
                        historyDb.deleteSession(session.id)
                        loadEmbeddedNotes()
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
        )
        binding.rvEmbeddedSessions.layoutManager = LinearLayoutManager(this)
        binding.rvEmbeddedSessions.adapter = notesAdapter
    }

    private fun loadEmbeddedNotes() {
        historyDb.deleteEmptySessions()
        embeddedSessions.clear()
        embeddedSessions.addAll(historyDb.getAllSessions())
        notesAdapter.notifyDataSetChanged()
        binding.tvNotesCount.text = "${embeddedSessions.size} 篇"
        binding.emptyNotesView.visibility = if (embeddedSessions.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun initViews() {
        selectProviderChip(prefs.selectedProvider)
        refreshProviderFields(prefs.selectedProvider)
        binding.etPrompt.setText(prefs.systemPrompt)

        binding.switchHybridCloud.isChecked = prefs.localHybridUseCloudTranslate
        selectHybridChip(prefs.hybridCloudProvider)
        refreshHybridUi()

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

        updateMiniPreview()
        updateHeroAndButtonStatus()
    }

    private fun selectProviderChip(provider: ApiProvider) {
        val chipId = when (provider) {
            ApiProvider.LOCAL_FREE -> R.id.chipLocalFree
            ApiProvider.DEEPSEEK -> R.id.chipDeepSeek
            ApiProvider.OPENAI -> R.id.chipOpenAi
            ApiProvider.GEMINI -> R.id.chipGemini
            ApiProvider.CLAUDE -> R.id.chipClaude
            ApiProvider.CUSTOM -> R.id.chipCustom
        }
        binding.chipGroupProvider.check(chipId)
    }

    private fun selectHybridChip(provider: ApiProvider) {
        val chipId = when (provider) {
            ApiProvider.DEEPSEEK -> R.id.chipHybridDeepSeek
            ApiProvider.OPENAI -> R.id.chipHybridOpenAi
            ApiProvider.GEMINI -> R.id.chipHybridGemini
            ApiProvider.CLAUDE -> R.id.chipHybridClaude
            ApiProvider.CUSTOM -> R.id.chipHybridCustom
            else -> R.id.chipHybridDeepSeek
        }
        binding.chipGroupHybridProvider.check(chipId)
    }

    private fun refreshProviderFields(provider: ApiProvider) {
        isUpdatingProviderUi = true
        binding.tvProviderHint.text = provider.description

        if (provider == ApiProvider.LOCAL_FREE) {
            binding.layoutCloudConfig.visibility = View.GONE
            binding.layoutLocalConfig.visibility = View.VISIBLE
            renderLocalModelCards()
            refreshHybridUi()
        } else {
            binding.layoutCloudConfig.visibility = View.VISIBLE
            binding.layoutLocalConfig.visibility = View.GONE
            binding.tilApiKey.hint = "${provider.displayName} API Key"
            binding.etApiKey.setText(prefs.getApiKey(provider))
            binding.etBaseUrl.setText(prefs.getBaseUrl(provider))
            binding.etModel.setText(prefs.getModel(provider))
        }
        isUpdatingProviderUi = false
        updateHeroAndButtonStatus()
    }

    private fun refreshHybridUi() {
        val enabled = prefs.localHybridUseCloudTranslate
        binding.layoutHybridSelector.visibility = if (enabled) View.VISIBLE else View.GONE
        if (!enabled) return

        val chosen = prefs.hybridCloudProvider
        val key = prefs.getApiKey(chosen)
        val modelName = prefs.getModel(chosen)
        if (key.isNotBlank()) {
            binding.tvHybridStatus.text = "✓ 已就绪：将使用 ${chosen.shortName} ($modelName) 润色译文"
            binding.tvHybridStatus.setTextColor(ContextCompat.getColor(this, R.color.status_active))
        } else {
            binding.tvHybridStatus.text = "⚠ 尚未填写 ${chosen.shortName} 的 API Key，请先切换到上方「${chosen.shortName}」标签填写"
            binding.tvHybridStatus.setTextColor(ContextCompat.getColor(this, R.color.error_red))
        }
    }

    private fun updateMiniPreview() {
        val fontSize = prefs.fontSizeSp
        val opacity = prefs.opacityPercent.coerceIn(20, 90)
        val alpha = (opacity / 100f * 255).toInt()
        binding.previewOverlayContainer.background?.mutate()?.alpha = alpha
        binding.tvPreviewCurr.textSize = fontSize.toFloat()
        binding.tvPreviewPrev.textSize = (fontSize - 3).coerceAtLeast(11).toFloat()
        binding.tvPreviewPrev.visibility = if (prefs.bilingual) View.VISIBLE else View.GONE
    }

    private fun updateHeroAndButtonStatus() {
        val provider = prefs.selectedProvider
        val engineTitle = if (provider == ApiProvider.LOCAL_FREE) {
            val spec = LocalModelCatalog.findById(prefs.selectedLocalModelId)
            val downloaded = localModelManager.isDownloaded(spec)
            if (prefs.localHybridUseCloudTranslate) {
                "本地 ${spec.name} + ${prefs.hybridCloudProvider.shortName}"
            } else {
                val suffix = if (downloaded) "（离线就绪）" else "（待下载）"
                "本地免费 · ${spec.name}$suffix"
            }
        } else {
            "${provider.shortName} · ${prefs.getModel(provider)}"
        }

        val audioText = if (prefs.useMic) "麦克风收音" else "系统内录"
        val modeText = if (prefs.bilingual) "原文 + 中文双语" else "仅显示中文"

        binding.tvHeroEngine.text = engineTitle
        binding.tvHeroMeta.text = "$audioText · $modeText"

        if (CaptureService.isRunning) {
            binding.cardHero.setBackgroundResource(R.drawable.bg_hero_card_active)
            binding.tvHeroStatusBadge.text = "● 实时运行中"
            binding.btnToggleService.text = "停止悬浮翻译"
            binding.btnToggleService.setTextColor(ContextCompat.getColor(this, R.color.error_red))
        } else {
            binding.cardHero.setBackgroundResource(R.drawable.bg_hero_card)
            binding.tvHeroStatusBadge.text = "● 已就绪"
            binding.btnToggleService.text = "启动悬浮翻译"
            binding.btnToggleService.setTextColor(ContextCompat.getColor(this, R.color.brand_primary))
        }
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
                card.btnModelAction.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#EEF2FF"))
                card.btnModelAction.setTextColor(Color.parseColor("#2563EB"))
                card.btnDeleteModel.visibility = View.VISIBLE
            }
            isDownloaded -> {
                card.layoutProgress.visibility = View.GONE
                card.btnModelAction.isEnabled = true
                card.btnModelAction.text = "使用此模型"
                card.btnModelAction.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#F1F5F9"))
                card.btnModelAction.setTextColor(Color.parseColor("#0F172A"))
                card.btnDeleteModel.visibility = View.VISIBLE
            }
            else -> {
                card.layoutProgress.visibility = View.GONE
                card.btnModelAction.isEnabled = true
                card.btnModelAction.text = "下载模型 (${spec.sizeLabel})"
                card.btnModelAction.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#2563EB"))
                card.btnModelAction.setTextColor(Color.WHITE)
                card.btnDeleteModel.visibility = View.GONE
            }
        }

        card.btnModelAction.setOnClickListener {
            if (isDownloaded) {
                prefs.selectedLocalModelId = spec.id
                renderLocalModelCards()
                updateHeroAndButtonStatus()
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
                    updateHeroAndButtonStatus()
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
                updateHeroAndButtonStatus()
            }.onFailure { err ->
                Toast.makeText(this@MainActivity, "下载失败: ${err.message}", Toast.LENGTH_LONG).show()
                renderLocalModelCards()
            }
        }
    }

    private fun switchTab(tabId: Int) {
        binding.tabDashboard.visibility = if (tabId == R.id.nav_dashboard) View.VISIBLE else View.GONE
        binding.tabModels.visibility = if (tabId == R.id.nav_models) View.VISIBLE else View.GONE
        binding.tabNotes.visibility = if (tabId == R.id.nav_notes) View.VISIBLE else View.GONE

        if (tabId == R.id.nav_dashboard) {
            updateHeroAndButtonStatus()
        } else if (tabId == R.id.nav_notes) {
            loadEmbeddedNotes()
        } else if (tabId == R.id.nav_models) {
            refreshHybridUi()
        }
    }

    private fun bindEvents() {
        // 底部导航 3-Tab 切换
        binding.bottomNav.setOnItemSelectedListener { item ->
            switchTab(item.itemId)
            true
        }

        // Hero 卡片右上角快捷跳转引擎页
        binding.btnQuickSwitchEngine.setOnClickListener {
            binding.bottomNav.selectedItemId = R.id.nav_models
        }

        // 引擎页：切换厂商
        binding.chipGroupProvider.setOnCheckedStateChangeListener { _, checkedIds ->
            val checkedId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val provider = when (checkedId) {
                R.id.chipLocalFree -> ApiProvider.LOCAL_FREE
                R.id.chipDeepSeek -> ApiProvider.DEEPSEEK
                R.id.chipOpenAi -> ApiProvider.OPENAI
                R.id.chipGemini -> ApiProvider.GEMINI
                R.id.chipClaude -> ApiProvider.CLAUDE
                R.id.chipCustom -> ApiProvider.CUSTOM
                else -> ApiProvider.LOCAL_FREE
            }
            if (prefs.selectedProvider != provider) {
                prefs.selectedProvider = provider
                refreshProviderFields(provider)
            }
        }

        // 混合润色开关
        binding.switchHybridCloud.setOnCheckedChangeListener { _, isChecked ->
            prefs.localHybridUseCloudTranslate = isChecked
            refreshHybridUi()
            updateHeroAndButtonStatus()
        }

        // 混合润色指定云端厂商
        binding.chipGroupHybridProvider.setOnCheckedStateChangeListener { _, checkedIds ->
            val checkedId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val chosen = when (checkedId) {
                R.id.chipHybridDeepSeek -> ApiProvider.DEEPSEEK
                R.id.chipHybridOpenAi -> ApiProvider.OPENAI
                R.id.chipHybridGemini -> ApiProvider.GEMINI
                R.id.chipHybridClaude -> ApiProvider.CLAUDE
                R.id.chipHybridCustom -> ApiProvider.CUSTOM
                else -> ApiProvider.DEEPSEEK
            }
            prefs.hybridCloudProvider = chosen
            refreshHybridUi()
            updateHeroAndButtonStatus()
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
            updateHeroAndButtonStatus()
        }

        binding.rgSubtitleMode.setOnCheckedChangeListener { _, checkedId ->
            prefs.bilingual = (checkedId == R.id.rbBilingual)
            updateMiniPreview()
            updateHeroAndButtonStatus()
        }

        binding.sliderFontSize.addOnChangeListener { _, value, _ ->
            val size = value.toInt()
            prefs.fontSizeSp = size
            binding.tvFontSizeValue.text = "$size sp"
            updateMiniPreview()
        }

        binding.sliderOpacity.addOnChangeListener { _, value, _ ->
            val opacity = value.toInt()
            prefs.opacityPercent = opacity
            binding.tvOpacityValue.text = "$opacity %"
            updateMiniPreview()
        }

        binding.btnToggleService.setOnClickListener {
            if (CaptureService.isRunning) {
                stopCaptureService()
            } else {
                startWorkflow()
            }
        }
    }

    private fun startWorkflow() {
        val provider = prefs.selectedProvider
        if (provider == ApiProvider.LOCAL_FREE) {
            val selectedModel = LocalModelCatalog.findById(prefs.selectedLocalModelId)
            if (!localModelManager.isDownloaded(selectedModel)) {
                Toast.makeText(this, "请先在「引擎」页下载一个本地语音模型", Toast.LENGTH_LONG).show()
                binding.bottomNav.selectedItemId = R.id.nav_models
                return
            }
            if (prefs.localHybridUseCloudTranslate && AiTranslationClient.fromHybridSelection(prefs) == null) {
                val chosen = prefs.hybridCloudProvider
                Toast.makeText(
                    this,
                    "混合润色已指定 ${chosen.shortName}，请先在「引擎」页填写其 API Key",
                    Toast.LENGTH_LONG
                ).show()
                binding.bottomNav.selectedItemId = R.id.nav_models
                return
            }
        } else {
            if (prefs.apiKey.isBlank()) {
                Toast.makeText(this, "请先在「引擎」页填写 ${provider.shortName} API Key", Toast.LENGTH_SHORT).show()
                binding.bottomNav.selectedItemId = R.id.nav_models
                return
            }

            if (provider == ApiProvider.CLAUDE &&
                prefs.getApiKey(ApiProvider.DEEPSEEK).isBlank() &&
                prefs.getApiKey(ApiProvider.OPENAI).isBlank()
            ) {
                Toast.makeText(
                    this,
                    "Claude 需借用 DeepSeek 或 ChatGPT 的 Key 进行语音识别，请先填写其中一个",
                    Toast.LENGTH_LONG
                ).show()
                binding.bottomNav.selectedItemId = R.id.nav_models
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
        binding.root.postDelayed({ updateHeroAndButtonStatus() }, 300)
    }

    private fun stopCaptureService() {
        val serviceIntent = Intent(this, CaptureService::class.java).apply {
            action = CaptureService.ACTION_STOP
        }
        startService(serviceIntent)
        binding.root.postDelayed({ updateHeroAndButtonStatus() }, 300)
    }

    private class EmbeddedSessionAdapter(
        private val items: List<TranscriptSession>,
        private val onClick: (TranscriptSession) -> Unit,
        private val onDelete: (TranscriptSession) -> Unit
    ) : RecyclerView.Adapter<EmbeddedSessionAdapter.ViewHolder>() {

        private val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

        class ViewHolder(val binding: ItemHistorySessionBinding) :
            RecyclerView.ViewHolder(binding.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val binding = ItemHistorySessionBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return ViewHolder(binding)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = items[position]
            holder.binding.tvSessionTitle.text = item.title
            holder.binding.tvProviderTag.text = item.provider
            holder.binding.tvPreview.text = item.preview.ifBlank { "暂无预览" }
            holder.binding.tvMeta.text = "${dateFmt.format(Date(item.startTime))} · 共 ${item.entryCount} 句双语"

            holder.binding.root.setOnClickListener { onClick(item) }
            holder.binding.btnDelete.setOnClickListener { onDelete(item) }
        }

        override fun getItemCount(): Int = items.size
    }
}
