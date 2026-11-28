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
import com.livesub.util.RemoteAppConfig
import com.livesub.util.RemoteConfigManager
import com.livesub.util.TargetLanguage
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
    private lateinit var remoteConfigManager: RemoteConfigManager
    private var cachedRemoteConfig: RemoteAppConfig? = null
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
            val msg = if (prefs.isEnglishUi) "Audio projection permission denied" else "未授予音频投射权限，无法内录"
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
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
            val msg = if (prefs.isEnglishUi) "Microphone permission is required" else "必须授予麦克风/录音权限才能捕获音频"
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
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
        remoteConfigManager = RemoteConfigManager(this)

        setupNotesList()
        initViews()
        bindEvents()
        applyLanguage()
        checkRemoteConfigAndUpdates()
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
            isEnglishProvider = { prefs.isEnglishUi },
            onClick = { session ->
                val intent = Intent(this, HistoryDetailActivity::class.java).apply {
                    putExtra(HistoryDetailActivity.EXTRA_SESSION_ID, session.id)
                }
                startActivity(intent)
            },
            onDelete = { session ->
                val en = prefs.isEnglishUi
                AlertDialog.Builder(this)
                    .setTitle(if (en) "Delete this note?" else "删除这条笔记？")
                    .setMessage(if (en) "Bilingual records in \"${session.title}\" cannot be recovered." else "删除后「${session.title}」的双语记录将无法恢复。")
                    .setPositiveButton(if (en) "Delete" else "删除") { _, _ ->
                        historyDb.deleteSession(session.id)
                        loadEmbeddedNotes()
                    }
                    .setNegativeButton(if (en) "Cancel" else "取消", null)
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
        val en = prefs.isEnglishUi
        binding.tvNotesCount.text = if (en) "${embeddedSessions.size} notes" else "${embeddedSessions.size} 篇"
        binding.emptyNotesView.visibility = if (embeddedSessions.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun initViews() {
        selectProviderChip(prefs.selectedProvider)
        refreshProviderFields(prefs.selectedProvider)

        binding.switchHybridCloud.isChecked = prefs.localHybridUseCloudTranslate
        selectHybridChip(prefs.hybridCloudProvider)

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
    }

    private fun applyLanguage() {
        val en = prefs.isEnglishUi

        // 顶部栏
        binding.tvBrandTag.text = if (en) "Live Captions" else "实时字幕"
        binding.btnToggleLang.text = if (en) "中文" else "EN"
        binding.btnQuickSwitchEngine.text = if (en) "Engines ›" else "切换引擎 ›"

        // 音源、目标语言与展示
        binding.tvAudioSectionTitle.text = if (en) "Audio Source" else "音源捕获"
        binding.rbInternalAudio.text = if (en) "System Audio (Single App or Full Screen)" else "系统内录（可选单个应用或整屏）"
        binding.rbMicAudio.text = if (en) "Microphone (Fallback Mode)" else "麦克风收音（防平台禁内录兜底）"
        binding.tvTargetLangTitle.text = if (en) "Translate To" else "目标翻译语言"
        binding.tvTargetLangValue.text = "${prefs.targetLanguage.label(en)} ›"
        binding.tvSubtitleSectionTitle.text = if (en) "Display Mode" else "字幕展示"
        binding.rbOnlyChinese.text = if (en) "Translation Only" else "仅显示译文"
        binding.rbBilingual.text = if (en) "Bilingual (Orig + Trans)" else "原文 + 译文双语"

        // 样式与微预览
        binding.tvAppearanceTitle.text = if (en) "Overlay Style (Live Preview)" else "悬浮窗外观（实时预览）"
        binding.tvPreviewLabel.text = if (en) "LiveSub Preview" else "LiveSub 预览"
        binding.tvPreviewCurr.text = if (en) "Welcome to the live stream, can you hear me?" else "欢迎来到直播间，大家听得清吗？"
        binding.tvFontSizeLabel.text = if (en) "Font Size" else "字幕字号"
        binding.tvOpacityLabel.text = if (en) "Background Opacity" else "背景不透明度"
        binding.tvOpenSourceNote.text = if (en) {
            "100% Open Source · Keys & Notes Stored Locally"
        } else {
            "完全开源 · 密钥与双语笔记仅存本地"
        }
        renderRemoteCards()

        // 引擎页
        binding.tvEnginesTitle.text = if (en) "Speech & Translation Engines" else "语音与翻译引擎"
        binding.tvEnginesSub.text = if (en) "Free offline on-device models, or connect your own cloud API" else "0 元本地离线模型开箱即用，或自由接入云端大模型"
        binding.chipLocalFree.text = ApiProvider.LOCAL_FREE.label(en)
        binding.chipCustom.text = ApiProvider.CUSTOM.label(en)
        binding.chipHybridCustom.text = ApiProvider.CUSTOM.label(en)
        binding.tvHybridTitle.text = if (en) "Hybrid Polish Mode (Save 95%)" else "混合润色模式（省 95% 费用）"
        binding.tvHybridSub.text = if (en) "Free local ASR + selected cloud LLM for natural translation" else "本地免费转文字 + 指定云端大模型口语润色"
        binding.tvHybridPickLabel.text = if (en) "Cloud provider for polishing:" else "指定润色使用的云端厂商："
        binding.tilBaseUrl.hint = if (en) "Base URL (Custom proxy supported)" else "Base URL (支持中转站)"
        binding.tilModel.hint = if (en) "Model Name" else "模型名称"
        binding.tilPrompt.hint = if (en) "System Prompt" else "翻译提示词 (System Prompt)"

        // 笔记页
        binding.tvNotesTitle.text = if (en) "Bilingual Notes" else "双语历史笔记"
        binding.tvEmptyNotesTitle.text = if (en) "No Stream Notes Yet" else "暂无直播笔记"
        binding.tvEmptyNotesSub.text = if (en) {
            "Every translated line during live captions\nwill be automatically saved here as bilingual notes"
        } else {
            "开启悬浮翻译后，每一句识别与翻译的双语内容\n都会自动整理成笔记保存在这里"
        }

        // 底部导航文案
        binding.bottomNav.menu.findItem(R.id.nav_dashboard)?.title = if (en) "Home" else "主页"
        binding.bottomNav.menu.findItem(R.id.nav_models)?.title = if (en) "Engines" else "引擎"
        binding.bottomNav.menu.findItem(R.id.nav_notes)?.title = if (en) "Notes" else "笔记"

        // 同步刷新动态区域
        isUpdatingProviderUi = true
        binding.etPrompt.setText(prefs.systemPrompt)
        isUpdatingProviderUi = false

        refreshProviderFields(prefs.selectedProvider)
        refreshHybridUi()
        updateHeroAndButtonStatus()
        loadEmbeddedNotes()
    }

    private fun showTargetLanguageDialog() {
        val en = prefs.isEnglishUi
        val items = TargetLanguage.entries.map { it.label(en) }.toTypedArray()
        val currentIdx = TargetLanguage.entries.indexOf(prefs.targetLanguage).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle(if (en) "Translate Subtitles Into" else "选择目标翻译语言")
            .setSingleChoiceItems(items, currentIdx) { dialog, which ->
                val chosen = TargetLanguage.entries[which]
                prefs.targetLanguage = chosen
                // 同步重置云端默认提示词以匹配新的目标语言
                prefs.resetPromptToTargetDefault()
                isUpdatingProviderUi = true
                binding.etPrompt.setText(prefs.systemPrompt)
                isUpdatingProviderUi = false

                binding.tvTargetLangValue.text = "${chosen.label(en)} ›"
                updateHeroAndButtonStatus()
                dialog.dismiss()
            }
            .setNegativeButton(if (en) "Cancel" else "取消", null)
            .show()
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
        val en = prefs.isEnglishUi
        isUpdatingProviderUi = true
        binding.tvProviderHint.text = provider.desc(en)

        if (provider == ApiProvider.LOCAL_FREE) {
            binding.layoutCloudConfig.visibility = View.GONE
            binding.layoutLocalConfig.visibility = View.VISIBLE
            renderLocalModelCards()
            refreshHybridUi()
        } else {
            binding.layoutCloudConfig.visibility = View.VISIBLE
            binding.layoutLocalConfig.visibility = View.GONE
            binding.tilApiKey.hint = "${provider.label(en)} API Key"
            binding.etApiKey.setText(prefs.getApiKey(provider))
            binding.etBaseUrl.setText(prefs.getBaseUrl(provider))
            binding.etModel.setText(prefs.getModel(provider))
            binding.etPrompt.setText(prefs.systemPrompt)
        }
        isUpdatingProviderUi = false
        updateHeroAndButtonStatus()
    }

    private fun refreshHybridUi() {
        val en = prefs.isEnglishUi
        val enabled = prefs.localHybridUseCloudTranslate
        binding.layoutHybridSelector.visibility = if (enabled) View.VISIBLE else View.GONE
        if (!enabled) return

        val chosen = prefs.hybridCloudProvider
        val key = prefs.getApiKey(chosen)
        val modelName = prefs.getModel(chosen)
        if (key.isNotBlank()) {
            binding.tvHybridStatus.text = if (en) {
                "✓ Ready: polishing with ${chosen.label(true)} ($modelName)"
            } else {
                "✓ 已就绪：将使用 ${chosen.label(false)} ($modelName) 润色译文"
            }
            binding.tvHybridStatus.setTextColor(ContextCompat.getColor(this, R.color.status_active))
        } else {
            binding.tvHybridStatus.text = if (en) {
                "⚠ Missing ${chosen.label(true)} API Key — switch to ${chosen.label(true)} tab above"
            } else {
                "⚠ 尚未填写 ${chosen.label(false)} 的 API Key，请先切换到上方「${chosen.label(false)}」标签填写"
            }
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
        val en = prefs.isEnglishUi
        val provider = prefs.selectedProvider
        val engineTitle = if (provider == ApiProvider.LOCAL_FREE) {
            val spec = LocalModelCatalog.findById(prefs.selectedLocalModelId)
            val downloaded = localModelManager.isDownloaded(spec)
            if (prefs.localHybridUseCloudTranslate) {
                val prefix = if (en) "Local " else "本地 "
                "$prefix${spec.name} + ${prefs.hybridCloudProvider.label(en)}"
            } else {
                val suffix = when {
                    downloaded && en -> " (Ready)"
                    downloaded -> "（离线就绪）"
                    en -> " (Download needed)"
                    else -> "（待下载）"
                }
                "${provider.label(en)} · ${spec.name}$suffix"
            }
        } else {
            "${provider.label(en)} · ${prefs.getModel(provider)}"
        }

        val audioText = if (prefs.useMic) {
            if (en) "Microphone" else "麦克风收音"
        } else {
            if (en) "System Audio" else "系统内录"
        }
        val modeText = if (prefs.bilingual) {
            if (en) "Bilingual" else "双语模式"
        } else {
            if (en) "Translation Only" else "仅译文"
        }
        val targetShort = prefs.targetLanguage.resolvePromptLanguageName()

        binding.tvHeroEngine.text = engineTitle
        binding.tvHeroMeta.text = "$audioText · $modeText · → $targetShort"

        if (CaptureService.isRunning) {
            binding.cardHero.setBackgroundResource(R.drawable.bg_hero_card_active)
            binding.tvHeroStatusBadge.text = if (en) "● Live Running" else "● 实时运行中"
            binding.tvHeroStatusBadge.setTextColor(Color.parseColor("#10B981"))
            binding.btnToggleService.text = if (en) "Stop Subtitles" else "停止悬浮翻译"
            binding.btnToggleService.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#27272A"))
            binding.btnToggleService.setTextColor(Color.WHITE)
        } else {
            binding.cardHero.setBackgroundResource(R.drawable.bg_hero_card)
            binding.tvHeroStatusBadge.text = if (en) "● Ready" else "● 已就绪"
            binding.tvHeroStatusBadge.setTextColor(Color.parseColor("#E4E4E7"))
            binding.btnToggleService.text = if (en) "Start Floating Subtitles" else "启动悬浮翻译"
            binding.btnToggleService.backgroundTintList = ColorStateList.valueOf(Color.WHITE)
            binding.btnToggleService.setTextColor(Color.parseColor("#09090B"))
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
        val en = prefs.isEnglishUi
        val isDownloaded = localModelManager.isDownloaded(spec)
        val isSelected = isDownloaded && spec.id == selectedId
        val isDownloading = downloadingModels.contains(spec.id)

        card.cardModelRoot.setBackgroundResource(
            if (isSelected) R.drawable.bg_apple_card_selected else R.drawable.bg_apple_card
        )

        card.tvModelName.text = spec.name
        card.tvModelVendor.text = spec.vendor
        card.tvModelSize.text = spec.sizeLabel
        card.tvModelRam.text = if (en) spec.ramLabelEn else spec.ramLabel
        card.tvModelLanguages.text = if (en) spec.languagesEn else spec.languages
        card.tvModelDesc.text = if (en) spec.descriptionEn else spec.description

        // 黑白极简角标：选中黑底白字，未选中浅灰底黑字
        card.tvModelBadge.text = if (en) spec.badgeEn else spec.badge
        val badgeDrawable = GradientDrawable().apply {
            cornerRadius = 8f * resources.displayMetrics.density
            if (isSelected) {
                setColor(Color.parseColor("#09090B"))
            } else {
                setColor(Color.parseColor("#F4F4F5"))
                setStroke((1 * resources.displayMetrics.density).toInt(), Color.parseColor("#E4E4E7"))
            }
        }
        card.tvModelBadge.background = badgeDrawable
        card.tvModelBadge.setTextColor(if (isSelected) Color.WHITE else Color.parseColor("#18181B"))

        when {
            isDownloading -> {
                card.layoutProgress.visibility = View.VISIBLE
                card.btnModelAction.isEnabled = false
                card.btnModelAction.text = if (en) "Downloading..." else "下载中..."
                card.btnDeleteModel.visibility = View.GONE
            }
            isSelected -> {
                card.layoutProgress.visibility = View.GONE
                card.btnModelAction.isEnabled = false
                card.btnModelAction.text = if (en) "✓ Active" else "✓ 当前使用中"
                card.btnModelAction.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#F4F4F5"))
                card.btnModelAction.setTextColor(Color.parseColor("#09090B"))
                card.btnDeleteModel.visibility = View.VISIBLE
            }
            isDownloaded -> {
                card.layoutProgress.visibility = View.GONE
                card.btnModelAction.isEnabled = true
                card.btnModelAction.text = if (en) "Use Model" else "使用此模型"
                card.btnModelAction.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#E4E4E7"))
                card.btnModelAction.setTextColor(Color.parseColor("#09090B"))
                card.btnDeleteModel.visibility = View.VISIBLE
            }
            else -> {
                card.layoutProgress.visibility = View.GONE
                card.btnModelAction.isEnabled = true
                card.btnModelAction.text = if (en) "Download (${spec.sizeLabel})" else "下载模型 (${spec.sizeLabel})"
                card.btnModelAction.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#09090B"))
                card.btnModelAction.setTextColor(Color.WHITE)
                card.btnDeleteModel.visibility = View.GONE
            }
        }

        card.btnModelAction.setOnClickListener {
            if (isDownloaded) {
                prefs.selectedLocalModelId = spec.id
                renderLocalModelCards()
                updateHeroAndButtonStatus()
                val msg = if (en) "Switched to ${spec.name}" else "已切换为 ${spec.name}"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            } else {
                startModelDownload(card, spec)
            }
        }

        card.btnDeleteModel.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(if (en) "Delete local model?" else "删除本地模型？")
                .setMessage(if (en) "Delete \"${spec.name}\" to free ${spec.sizeLabel}. You can re-download anytime." else "删除「${spec.name}」可释放约 ${spec.sizeLabel} 手机空间，随时可重新下载。")
                .setPositiveButton(if (en) "Delete" else "删除") { _, _ ->
                    localModelManager.deleteModel(spec)
                    renderLocalModelCards()
                    updateHeroAndButtonStatus()
                }
                .setNegativeButton(if (en) "Cancel" else "取消", null)
                .show()
        }
    }

    private fun startModelDownload(card: ItemLocalModelCardBinding, spec: LocalModelSpec) {
        if (downloadingModels.contains(spec.id)) return
        val en = prefs.isEnglishUi
        downloadingModels.add(spec.id)
        card.layoutProgress.visibility = View.VISIBLE
        card.progressDownload.progress = 0
        card.tvProgressStatus.text = if (en) "Connecting..." else "正在连接镜像源..."
        card.btnModelAction.isEnabled = false
        card.btnModelAction.text = if (en) "Downloading..." else "下载中..."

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
                val msg = if (en) "${spec.name} ready!" else "${spec.name} 下载完成并已启用！"
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                renderLocalModelCards()
                updateHeroAndButtonStatus()
            }.onFailure { err ->
                Toast.makeText(this@MainActivity, "Download failed: ${err.message}", Toast.LENGTH_LONG).show()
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
        // 中英双语一键切换（同时在未手动自定义时同步切换默认目标语言与提示词）
        binding.btnToggleLang.setOnClickListener {
            val nextLang = if (prefs.isEnglishUi) "zh" else "en"
            prefs.appLanguage = nextLang
            if (prefs.targetLanguage == TargetLanguage.ZH && nextLang == "en") {
                prefs.targetLanguage = TargetLanguage.EN
                prefs.resetPromptToTargetDefault()
            } else if (prefs.targetLanguage == TargetLanguage.EN && nextLang == "zh") {
                prefs.targetLanguage = TargetLanguage.ZH
                prefs.resetPromptToTargetDefault()
            } else if (prefs.targetLanguage == TargetLanguage.AUTO) {
                prefs.resetPromptToTargetDefault()
            }
            applyLanguage()
        }

        // 选择全球目标翻译语言
        binding.rowTargetLanguage.setOnClickListener {
            showTargetLanguageDialog()
        }

        binding.bottomNav.setOnItemSelectedListener { item ->
            switchTab(item.itemId)
            true
        }

        binding.btnQuickSwitchEngine.setOnClickListener {
            binding.bottomNav.selectedItemId = R.id.nav_models
        }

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

        binding.switchHybridCloud.setOnCheckedChangeListener { _, isChecked ->
            prefs.localHybridUseCloudTranslate = isChecked
            refreshHybridUi()
            updateHeroAndButtonStatus()
        }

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
            if (!isUpdatingProviderUi) {
                prefs.systemPrompt = it?.toString() ?: ""
            }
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

        binding.btnDevX.setOnClickListener {
            openExternalUrl("https://x.com/MagNornsX")
        }

        binding.btnDevGithub.setOnClickListener {
            openExternalUrl("https://github.com/MagNorns/LiveSub")
        }
    }

    private fun checkRemoteConfigAndUpdates() {
        uiScope.launch {
            val config = remoteConfigManager.fetchConfig() ?: return@launch
            cachedRemoteConfig = config
            renderRemoteCards()
        }
    }

    private fun renderRemoteCards() {
        val config = cachedRemoteConfig ?: return
        val en = prefs.isEnglishUi

        // 1. 新版本自动检测提示横幅
        if (config.latestVersionCode > RemoteConfigManager.CURRENT_VERSION_CODE) {
            binding.cardUpdateBanner.visibility = View.VISIBLE
            binding.tvUpdateTitle.text = if (en) {
                "New Version v${config.latestVersionName} Available"
            } else {
                "发现新版本 v${config.latestVersionName}"
            }
            val note = if (en) config.updateNoteEn.ifBlank { config.updateNoteZh } else config.updateNoteZh
            binding.tvUpdateNote.text = note
            binding.tvUpdateNote.visibility = if (note.isBlank()) View.GONE else View.VISIBLE
            binding.tvUpdateAction.text = if (en) "Update ›" else "更新 ›"
            binding.cardUpdateBanner.setOnClickListener {
                openExternalUrl(config.updateUrl)
            }
        } else {
            binding.cardUpdateBanner.visibility = View.GONE
        }

        // 2. 云控原生推荐位卡片（默认 enabled=false 完全隐藏）
        val sp = config.sponsor
        val spTitle = if (en) sp.titleEn.ifBlank { sp.titleZh } else sp.titleZh
        val spSub = if (en) sp.subtitleEn.ifBlank { sp.subtitleZh } else sp.subtitleZh
        if (sp.enabled && spTitle.isNotBlank() && sp.url.isNotBlank()) {
            binding.cardRemoteSponsor.visibility = View.VISIBLE
            binding.tvSponsorBadge.text = if (en) sp.badgeEn else sp.badgeZh
            binding.tvSponsorTitle.text = spTitle
            binding.tvSponsorSub.text = spSub
            binding.tvSponsorSub.visibility = if (spSub.isBlank()) View.GONE else View.VISIBLE
            binding.cardRemoteSponsor.setOnClickListener {
                openExternalUrl(sp.url)
            }
        } else {
            binding.cardRemoteSponsor.visibility = View.GONE
        }
    }

    private fun openExternalUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(this, url, Toast.LENGTH_SHORT).show()
        }
    }

    private fun startWorkflow() {
        val en = prefs.isEnglishUi
        val provider = prefs.selectedProvider
        if (provider == ApiProvider.LOCAL_FREE) {
            val selectedModel = LocalModelCatalog.findById(prefs.selectedLocalModelId)
            if (!localModelManager.isDownloaded(selectedModel)) {
                Toast.makeText(
                    this,
                    if (en) "Please download a local model in the Engines tab first" else "请先在「引擎」页下载一个本地语音模型",
                    Toast.LENGTH_LONG
                ).show()
                binding.bottomNav.selectedItemId = R.id.nav_models
                return
            }
            if (prefs.localHybridUseCloudTranslate && AiTranslationClient.fromHybridSelection(prefs) == null) {
                val chosen = prefs.hybridCloudProvider
                Toast.makeText(
                    this,
                    if (en) "Hybrid mode requires ${chosen.label(true)} API Key" else "混合润色已指定 ${chosen.label(false)}，请先在「引擎」页填写其 API Key",
                    Toast.LENGTH_LONG
                ).show()
                binding.bottomNav.selectedItemId = R.id.nav_models
                return
            }
        } else {
            if (prefs.apiKey.isBlank()) {
                Toast.makeText(
                    this,
                    if (en) "Please enter ${provider.label(true)} API Key in Engines tab" else "请先在「引擎」页填写 ${provider.label(false)} API Key",
                    Toast.LENGTH_SHORT
                ).show()
                binding.bottomNav.selectedItemId = R.id.nav_models
                return
            }

            if (provider == ApiProvider.CLAUDE &&
                prefs.getApiKey(ApiProvider.DEEPSEEK).isBlank() &&
                prefs.getApiKey(ApiProvider.OPENAI).isBlank()
            ) {
                Toast.makeText(
                    this,
                    if (en) "Claude needs a DeepSeek or ChatGPT key for ASR" else "Claude 需借用 DeepSeek 或 ChatGPT 的 Key 进行语音识别，请先填写其中一个",
                    Toast.LENGTH_LONG
                ).show()
                binding.bottomNav.selectedItemId = R.id.nav_models
                return
            }
        }

        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(
                this,
                if (en) "Please grant Overlay permission to show floating subtitles" else "请授予悬浮窗权限以展示实时字幕",
                Toast.LENGTH_LONG
            ).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
            return
        }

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
            val en = prefs.isEnglishUi
            Toast.makeText(
                this,
                if (en) "Tip: Choose Entire Screen or target app in the dialog" else "提示：请在弹窗中选择【整个屏幕】或目标直播应用",
                Toast.LENGTH_LONG
            ).show()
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
        private val isEnglishProvider: () -> Boolean,
        private val onClick: (TranscriptSession) -> Unit,
        private val onDelete: (TranscriptSession) -> Unit
    ) : RecyclerView.Adapter<EmbeddedSessionAdapter.ViewHolder>() {

        private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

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
            val en = isEnglishProvider()
            holder.binding.tvSessionTitle.text = item.title
            holder.binding.tvProviderTag.text = item.provider
            holder.binding.tvPreview.text = item.preview.ifBlank { if (en) "No preview" else "暂无预览" }
            val timeStr = timeFmt.format(Date(item.startTime))
            holder.binding.tvMeta.text = if (en) {
                "${item.entryCount} lines · $timeStr"
            } else {
                "共 ${item.entryCount} 句 · $timeStr"
            }

            holder.binding.root.setOnClickListener { onClick(item) }
            holder.binding.btnDelete.setOnClickListener { onDelete(item) }
        }

        override fun getItemCount(): Int = items.size
    }
}
