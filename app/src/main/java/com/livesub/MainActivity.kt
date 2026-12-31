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
import com.livesub.local.LocalOfflineTranslator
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
    private var isDownloadingApkUpdate = false
    private var readyUpdateApkFile: java.io.File? = null
    private val uiScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private var isUpdatingProviderUi = false
    private val downloadingModels = mutableSetOf<String>()
    private var showEnginesSection = false
    private var showMoreLocalModels = false
    private var showAppearanceSection = false
    private var showAboutSection = false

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
        updateOrbAndEngineStatus()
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
        // 平滑兼容老版本纯云端用户：保留其已填 API Key/URL/模型，无缝切到统一单层引擎界面
        if (prefs.selectedProvider != ApiProvider.LOCAL_FREE) {
            val legacyCloud = prefs.selectedProvider
            prefs.hybridCloudProvider = legacyCloud
            if (prefs.getApiKey(legacyCloud).isNotBlank()) {
                prefs.localHybridUseCloudTranslate = true
            }
            prefs.selectedProvider = ApiProvider.LOCAL_FREE
        }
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

        binding.homeSnowView.configure(isDarkBackground = false, count = 32)
        binding.miniSnowView.configure(isDarkBackground = true, count = 14)
        binding.switchChristmasSnow.isChecked = prefs.christmasSnowEnabled
        applySnowVisibility()

        updateMiniPreview()
    }

    private fun applySnowVisibility() {
        val vis = if (prefs.christmasSnowEnabled) View.VISIBLE else View.GONE
        binding.homeSnowView.visibility = vis
        binding.miniSnowView.visibility = vis
    }

    private fun currentEngineShortTitle(): String {
        val en = prefs.isEnglishUi
        val provider = prefs.selectedProvider
        return if (provider == ApiProvider.LOCAL_FREE) {
            val spec = LocalModelCatalog.findById(prefs.selectedLocalModelId)
            if (prefs.localHybridUseCloudTranslate) {
                "${spec.name} + ${prefs.hybridCloudProvider.label(en)}"
            } else {
                spec.name
            }
        } else {
            "${provider.label(en)} (${prefs.getModel(provider)})"
        }
    }

    private fun applyLanguage() {
        val en = prefs.isEnglishUi

        binding.btnToggleLang.text = if (en) "中文" else "EN"

        // 设置页文案
        binding.tvSettingsTitle.text = if (en) "Settings & About" else "偏好与关于"
        binding.tvAudioSectionTitle.text = if (en) "Audio Source" else "音源捕获"
        binding.rbInternalAudio.text = if (en) "System Audio (Single App or Full Screen)" else "系统内录（可选单个应用或整屏）"
        binding.rbMicAudio.text = if (en) "Microphone (Fallback Mode)" else "麦克风收音（防平台禁内录兜底）"
        binding.tvTargetLangTitle.text = if (en) "Translate To" else "目标翻译语言"
        binding.tvTargetLangValue.text = "${prefs.targetLanguage.label(en)} ›"
        binding.tvSubtitleSectionTitle.text = if (en) "Display Mode" else "字幕展示"
        binding.rbOnlyChinese.text = if (en) "Translation Only" else "仅显示译文"
        binding.rbBilingual.text = if (en) "Bilingual (Orig + Trans)" else "原文 + 译文双语"

        binding.tvAppearanceTitle.text = if (en) "Overlay Style & Effects" else "悬浮窗外观与特效"
        binding.tvAboutTitle.text = if (en) "About LiveSub v5.2.0" else "关于 LiveSub v5.2.0"
        binding.tvMoreModelsLabel.text = if (en) "More Offline Models (SenseVoice / Whisper)" else "更多离线模型（SenseVoice / Whisper）"
        binding.tvSnowTitle.text = if (en) "❄️ Christmas Snowfall" else "❄️ 圣诞雪花氛围"
        binding.tvSnowSub.text = if (en) "Subtle drifting snow on Home & subtitle overlay" else "主页与悬浮窗柔和飘雪（极低功耗）"
        binding.tvPreviewCurr.text = if (en) "Welcome to the live stream, can you hear me?" else "欢迎来到直播间，大家听得清吗？"
        binding.tvFontSizeLabel.text = if (en) "Font Size" else "字幕字号"
        binding.tvOpacityLabel.text = if (en) "Background Opacity" else "背景不透明度"
        binding.tvOpenSourceNote.text = if (en) {
            "100% Open Source · Keys & Notes Stored Locally"
        } else {
            "完全开源 · 密钥与双语笔记仅存本地"
        }
        binding.btnSponsorCoffee.visibility = if (en) View.GONE else View.VISIBLE

        // 引擎页文案
        binding.tvEnginesTitle.text = if (en) "Speech & Translation Engines" else "语音与翻译引擎"
        binding.tvEnginesSub.text = if (en) {
            "Offline translation packs are pre-downloaded together with local models"
        } else {
            "下载本地模型时将自动预置离线翻译语言包，开播零等待"
        }
        binding.chipLocalFree.text = ApiProvider.LOCAL_FREE.label(en)
        binding.chipCustom.text = ApiProvider.CUSTOM.label(en)
        binding.chipHybridCustom.text = ApiProvider.CUSTOM.label(en)
        binding.tvHybridTitle.text = if (en) "Hybrid Polish Mode (Save 95%)" else "混合润色模式（省 95% 费用）"
        binding.tvHybridSub.text = if (en) "Free local ASR + selected cloud LLM for natural translation" else "本地免费转文字 + 指定云端大模型口语润色"
        binding.tvHybridPickLabel.text = if (en) "Cloud provider for polishing:" else "指定润色使用的云端厂商："
        binding.tilBaseUrl.hint = if (en) "Base URL (Custom proxy supported)" else "Base URL (支持中转站)"
        binding.tilModel.hint = if (en) "Model Name" else "模型名称"
        binding.tilPrompt.hint = if (en) "System Prompt" else "翻译提示词 (System Prompt)"

        // 笔记页文案
        binding.tvNotesTitle.text = if (en) "Bilingual Notes" else "双语历史笔记"
        binding.tvEmptyNotesTitle.text = if (en) "No Stream Notes Yet" else "暂无直播笔记"
        binding.tvEmptyNotesSub.text = if (en) {
            "Every translated line during live captions\nwill be automatically saved here as bilingual notes"
        } else {
            "开启悬浮翻译后，每一句识别与翻译的双语内容\n都会自动整理成笔记保存在这里"
        }

        // 3-Tab 底栏文案
        binding.bottomNav.menu.findItem(R.id.nav_dashboard)?.title = if (en) "Home" else "主页"
        binding.bottomNav.menu.findItem(R.id.nav_notes)?.title = if (en) "Notes" else "笔记"
        binding.bottomNav.menu.findItem(R.id.nav_settings)?.title = if (en) "Settings" else "设置"

        isUpdatingProviderUi = true
        binding.etPrompt.setText(prefs.systemPrompt)
        isUpdatingProviderUi = false

        refreshProviderFields(prefs.selectedProvider)
        refreshHybridUi()
        updateMiniPreview()
        updateOrbAndEngineStatus()
        loadEmbeddedNotes()
        renderRemoteCards()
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
                prefs.resetPromptToTargetDefault()
                isUpdatingProviderUi = true
                binding.etPrompt.setText(prefs.systemPrompt)
                isUpdatingProviderUi = false

                binding.tvTargetLangValue.text = "${chosen.label(en)} ›"
                dialog.dismiss()

                // 若本地已有下载模型，静默后台预热新目标语种的离线翻译包
                if (LocalModelCatalog.models.any { localModelManager.isDownloaded(it) }) {
                    uiScope.launch {
                        LocalOfflineTranslator.preDownloadPacksForTarget(
                            targetLangCode = chosen.resolveCode(),
                            isEnglishUi = en
                        )
                    }
                }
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
        updateOrbAndEngineStatus()
        updateMiniPreview()
    }

    private fun refreshHybridUi() {
        val en = prefs.isEnglishUi
        val enabled = prefs.localHybridUseCloudTranslate
        binding.layoutHybridSelector.visibility = if (enabled) View.VISIBLE else View.GONE
        binding.layoutCloudConfig.visibility = if (enabled) View.VISIBLE else View.GONE
        if (!enabled) return

        val chosen = prefs.hybridCloudProvider
        isUpdatingProviderUi = true
        binding.tilApiKey.hint = "${chosen.label(en)} API Key"
        binding.etApiKey.setText(prefs.getApiKey(chosen))
        binding.etBaseUrl.setText(prefs.getBaseUrl(chosen))
        binding.etModel.setText(prefs.getModel(chosen))
        binding.etPrompt.setText(prefs.systemPrompt)
        isUpdatingProviderUi = false

        val key = prefs.getApiKey(chosen)
        val modelName = prefs.getModel(chosen)
        if (key.isNotBlank()) {
            binding.tvHybridStatus.text = if (en) {
                "✓ Active: polishing with ${chosen.label(true)} ($modelName)"
            } else {
                "✓ 已生效：当前使用 ${chosen.label(false)} ($modelName) 润色译文"
            }
            binding.tvHybridStatus.setTextColor(ContextCompat.getColor(this, R.color.status_active))
        } else {
            binding.tvHybridStatus.text = if (en) {
                "Enter your ${chosen.label(true)} API Key below"
            } else {
                "请在下方填入 ${chosen.label(false)} 的 API Key"
            }
            binding.tvHybridStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        }
    }

    private fun updateMiniPreview() {
        val en = prefs.isEnglishUi
        val fontSize = prefs.fontSizeSp
        val opacity = prefs.opacityPercent.coerceIn(20, 90)
        val alpha = (opacity / 100f * 255).toInt()
        binding.previewOverlayContainer.background?.mutate()?.alpha = alpha
        binding.tvPreviewCurr.textSize = fontSize.toFloat()
        binding.tvPreviewPrev.textSize = (fontSize - 3).coerceAtLeast(11).toFloat()
        binding.tvPreviewPrev.visibility = if (prefs.bilingual) View.VISIBLE else View.GONE
        val suffix = if (en) "Live" else "实时转写"
        binding.tvPreviewLabel.text = "● ${currentEngineShortTitle()} · $suffix"
    }

    private fun updateOrbAndEngineStatus() {
        val en = prefs.isEnglishUi
        val provider = prefs.selectedProvider
        val baseTitle = currentEngineShortTitle()
        val pillText = if (provider == ApiProvider.LOCAL_FREE) {
            val spec = LocalModelCatalog.findById(prefs.selectedLocalModelId)
            val downloaded = localModelManager.isDownloaded(spec)
            if (!downloaded) {
                if (en) "$baseTitle (Not Installed)" else "$baseTitle（待下载）"
            } else {
                baseTitle
            }
        } else {
            baseTitle
        }
        binding.tvHomeEngine.text = pillText
        binding.tvEnginesSub.text = pillText

        val needsDownload = (provider == ApiProvider.LOCAL_FREE) && !localModelManager.isDownloaded(LocalModelCatalog.findById(prefs.selectedLocalModelId))
        binding.tvHomeGuideHint.text = if (needsDownload) {
            if (en) "First time? Tap the pill above to download 30MB offline engine" else "首次使用请点上方胶囊下载 30MB 离线引擎"
        } else {
            if (en) "Tap Start to capture audio · Tap pill to switch engine" else "点击大圆钮直接内录 · 点上方胶囊切换引擎"
        }

        if (CaptureService.isRunning) {
            binding.orbRingMid.setBackgroundResource(R.drawable.bg_orb_ring_active)
            binding.tvOrbLabel.text = if (en) "Tap to Stop" else "点击停止"
            binding.tvOrbSubStatus.text = if (en) "● Listening" else "● 正在聆听"
            binding.tvOrbSubStatus.setTextColor(Color.parseColor("#10B981"))
        } else {
            binding.orbRingMid.setBackgroundResource(R.drawable.bg_orb_ring)
            binding.tvOrbLabel.text = if (en) "Tap to Start" else "点击启动"
            binding.tvOrbSubStatus.text = if (en) "● Ready" else "● 已就绪"
            binding.tvOrbSubStatus.setTextColor(Color.parseColor("#A1A1AA"))
        }
    }

    private fun renderLocalModelCards() {
        val primaryContainer = binding.llLocalModelCards
        val extraContainer = binding.llExtraLocalModelCards
        primaryContainer.removeAllViews()
        extraContainer.removeAllViews()

        val selectedId = prefs.selectedLocalModelId
        val inflater = LayoutInflater.from(this)

        // 首屏仅展示当前选中或首推模型，其余收进“更多离线模型”折叠区，保持视觉极简
        val primarySpec = LocalModelCatalog.findById(selectedId)
        val primaryBinding = ItemLocalModelCardBinding.inflate(inflater, primaryContainer, false)
        bindModelCard(primaryBinding, primarySpec, selectedId)
        primaryContainer.addView(primaryBinding.root)

        val extraModels = LocalModelCatalog.models.filter { it.id != primarySpec.id }
        binding.rowMoreLocalModels.visibility = if (extraModels.isEmpty()) View.GONE else View.VISIBLE
        binding.llExtraLocalModelCards.visibility = if (showMoreLocalModels && extraModels.isNotEmpty()) View.VISIBLE else View.GONE
        binding.tvMoreModelsArrow.text = if (showMoreLocalModels) "▴" else "▾"

        for (spec in extraModels) {
            val cardBinding = ItemLocalModelCardBinding.inflate(inflater, extraContainer, false)
            bindModelCard(cardBinding, spec, selectedId)
            extraContainer.addView(cardBinding.root)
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
                card.btnModelAction.text = if (en) "Download (${spec.sizeLabel})" else "下载模型 + 语言包 (${spec.sizeLabel})"
                card.btnModelAction.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#09090B"))
                card.btnModelAction.setTextColor(Color.WHITE)
                card.btnDeleteModel.visibility = View.GONE
            }
        }

        card.btnModelAction.setOnClickListener {
            if (isDownloaded) {
                prefs.selectedLocalModelId = spec.id
                renderLocalModelCards()
                updateOrbAndEngineStatus()
                updateMiniPreview()
                val msg = if (en) "Switched to ${spec.name}" else "已切换为 ${spec.name}"
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            } else {
                startModelAndPackDownload(card, spec)
            }
        }

        card.btnDeleteModel.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(if (en) "Delete local model?" else "删除本地模型？")
                .setMessage(if (en) "Delete \"${spec.name}\" to free ${spec.sizeLabel}. You can re-download anytime." else "删除「${spec.name}」可释放约 ${spec.sizeLabel} 手机空间，随时可重新下载。")
                .setPositiveButton(if (en) "Delete" else "删除") { _, _ ->
                    localModelManager.deleteModel(spec)
                    renderLocalModelCards()
                    updateOrbAndEngineStatus()
                }
                .setNegativeButton(if (en) "Cancel" else "取消", null)
                .show()
        }
    }

    /**
     * 两阶段一体化下载：[1/2] 端侧语音识别模型 -> [2/2] 离线翻译语言包（避免进直播间才加载）
     */
    private fun startModelAndPackDownload(card: ItemLocalModelCardBinding, spec: LocalModelSpec) {
        if (downloadingModels.contains(spec.id)) return
        val en = prefs.isEnglishUi
        downloadingModels.add(spec.id)
        card.layoutProgress.visibility = View.VISIBLE
        card.progressDownload.progress = 0
        card.tvProgressStatus.text = if (en) "[1/2] Connecting..." else "[1/2] 正在连接高速镜像..."
        card.btnModelAction.isEnabled = false
        card.btnModelAction.text = if (en) "Downloading..." else "下载中..."

        uiScope.launch {
            val result = localModelManager.downloadModel(spec) { percent, statusText ->
                val scaledPct = (percent * 0.88f).toInt().coerceIn(0, 88)
                runOnUiThread {
                    card.progressDownload.progress = scaledPct
                    card.tvProgressStatus.text = "[1/2] $statusText"
                }
            }
            if (result.isSuccess) {
                runOnUiThread {
                    card.progressDownload.progress = 92
                    card.tvProgressStatus.text = if (en) {
                        "[2/2] Pre-loading offline translation pack..."
                    } else {
                        "[2/2] 正在预置离线翻译语言包 (~30MB)..."
                    }
                }
                LocalOfflineTranslator.preDownloadPacksForTarget(
                    targetLangCode = prefs.targetLanguage.resolveCode(),
                    isEnglishUi = en
                ) { status ->
                    runOnUiThread { card.tvProgressStatus.text = "[2/2] $status" }
                }
                downloadingModels.remove(spec.id)
                prefs.selectedLocalModelId = spec.id
                val msg = if (en) {
                    "${spec.name} & translation pack ready!"
                } else {
                    "${spec.name} 与离线翻译包已全部就绪！"
                }
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                renderLocalModelCards()
                updateOrbAndEngineStatus()
                updateMiniPreview()
            } else {
                downloadingModels.remove(spec.id)
                val err = result.exceptionOrNull()
                Toast.makeText(this@MainActivity, "Download failed: ${err?.message}", Toast.LENGTH_LONG).show()
                renderLocalModelCards()
            }
        }
    }

    private fun openEngineSettings() {
        showEnginesSection = true
        applyEnginesAccordionState()
        binding.bottomNav.selectedItemId = R.id.nav_settings
        binding.tabSettings.post { binding.tabSettings.smoothScrollTo(0, 0) }
    }

    private fun applyEnginesAccordionState() {
        binding.bodyEnginesAccordion.visibility = if (showEnginesSection) View.VISIBLE else View.GONE
        binding.tvEnginesArrow.text = if (showEnginesSection) "▴" else "▾"
    }

    private fun switchTab(tabId: Int) {
        binding.tabDashboard.visibility = if (tabId == R.id.nav_dashboard) View.VISIBLE else View.GONE
        binding.tabNotes.visibility = if (tabId == R.id.nav_notes) View.VISIBLE else View.GONE
        binding.tabSettings.visibility = if (tabId == R.id.nav_settings) View.VISIBLE else View.GONE

        when (tabId) {
            R.id.nav_dashboard -> updateOrbAndEngineStatus()
            R.id.nav_notes -> loadEmbeddedNotes()
            R.id.nav_settings -> {
                // 若尚未下载任何本地模型，进设置时自动展开引擎区方便新手引导
                if (prefs.selectedProvider == ApiProvider.LOCAL_FREE &&
                    !localModelManager.isDownloaded(LocalModelCatalog.findById(prefs.selectedLocalModelId))
                ) {
                    showEnginesSection = true
                }
                applyEnginesAccordionState()
                refreshHybridUi()
                updateMiniPreview()
            }
        }
    }

    private fun bindEvents() {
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

        binding.rowTargetLanguage.setOnClickListener {
            showTargetLanguageDialog()
        }

        binding.bottomNav.setOnItemSelectedListener { item ->
            switchTab(item.itemId)
            true
        }

        // 拦截底栏长按事件，去除 Material3 默认弹出的黑色文字 Tooltip 气泡
        for (i in 0 until binding.bottomNav.menu.size()) {
            val itemId = binding.bottomNav.menu.getItem(i).itemId
            binding.bottomNav.findViewById<View>(itemId)?.setOnLongClickListener { true }
        }

        binding.switchChristmasSnow.setOnCheckedChangeListener { _, isChecked ->
            prefs.christmasSnowEnabled = isChecked
            applySnowVisibility()
        }

        binding.pillCurrentEngine.setOnClickListener {
            openEngineSettings()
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
            updateOrbAndEngineStatus()
            updateMiniPreview()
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
            updateOrbAndEngineStatus()
            updateMiniPreview()
        }

        binding.etApiKey.doAfterTextChanged {
            if (!isUpdatingProviderUi) {
                val targetProv = if (prefs.selectedProvider == ApiProvider.LOCAL_FREE) prefs.hybridCloudProvider else prefs.selectedProvider
                prefs.setApiKey(targetProv, it?.toString() ?: "")
                if (prefs.selectedProvider == ApiProvider.LOCAL_FREE) {
                    val key = prefs.getApiKey(targetProv)
                    val en = prefs.isEnglishUi
                    binding.tvHybridStatus.text = if (key.isNotBlank()) {
                        if (en) "✓ Active: polishing with ${targetProv.label(true)}" else "✓ 已生效：当前使用 ${targetProv.label(false)} 润色译文"
                    } else {
                        if (en) "Enter your ${targetProv.label(true)} API Key below" else "请在下方填入 ${targetProv.label(false)} 的 API Key"
                    }
                    binding.tvHybridStatus.setTextColor(ContextCompat.getColor(this, if (key.isNotBlank()) R.color.status_active else R.color.text_secondary))
                }
            }
        }
        binding.etBaseUrl.doAfterTextChanged {
            if (!isUpdatingProviderUi) {
                val targetProv = if (prefs.selectedProvider == ApiProvider.LOCAL_FREE) prefs.hybridCloudProvider else prefs.selectedProvider
                prefs.setBaseUrl(targetProv, it?.toString() ?: "")
            }
        }
        binding.etModel.doAfterTextChanged {
            if (!isUpdatingProviderUi) {
                val targetProv = if (prefs.selectedProvider == ApiProvider.LOCAL_FREE) prefs.hybridCloudProvider else prefs.selectedProvider
                prefs.setModel(targetProv, it?.toString() ?: "")
                updateOrbAndEngineStatus()
                updateMiniPreview()
            }
        }
        binding.etPrompt.doAfterTextChanged {
            if (!isUpdatingProviderUi) {
                prefs.systemPrompt = it?.toString() ?: ""
            }
        }

        binding.rgAudioSource.setOnCheckedChangeListener { _, checkedId ->
            prefs.useMic = (checkedId == R.id.rbMicAudio)
        }

        binding.rgSubtitleMode.setOnCheckedChangeListener { _, checkedId ->
            prefs.bilingual = (checkedId == R.id.rbBilingual)
            updateMiniPreview()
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

        // 主页核心大圆钮点击
        binding.btnOrbToggle.setOnClickListener {
            if (CaptureService.isRunning) {
                stopCaptureService()
            } else {
                startWorkflow()
            }
        }

        binding.headerEnginesAccordion.setOnClickListener {
            showEnginesSection = !showEnginesSection
            applyEnginesAccordionState()
        }

        binding.rowMoreLocalModels.setOnClickListener {
            showMoreLocalModels = !showMoreLocalModels
            binding.llExtraLocalModelCards.visibility = if (showMoreLocalModels) View.VISIBLE else View.GONE
            binding.tvMoreModelsArrow.text = if (showMoreLocalModels) "▴" else "▾"
        }

        binding.headerAppearanceAccordion.setOnClickListener {
            showAppearanceSection = !showAppearanceSection
            binding.bodyAppearanceAccordion.visibility = if (showAppearanceSection) View.VISIBLE else View.GONE
            binding.tvAppearanceArrow.text = if (showAppearanceSection) "▴" else "▾"
        }

        binding.headerAboutAccordion.setOnClickListener {
            showAboutSection = !showAboutSection
            binding.bodyAboutAccordion.visibility = if (showAboutSection) View.VISIBLE else View.GONE
            binding.tvAboutArrow.text = if (showAboutSection) "▴" else "▾"
        }

        binding.btnDevX.setOnClickListener {
            openExternalUrl("https://x.com/MagNornsX")
        }

        binding.btnDevGithub.setOnClickListener {
            openExternalUrl("https://github.com/MagNorns/LiveSub")
        }

        binding.btnSponsorCoffee.setOnClickListener {
            showWeChatSponsorDialog()
        }
    }

    private fun showWeChatSponsorDialog() {
        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val qrSize = (220 * density).toInt()

        val container = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            setPadding(pad, (14 * density).toInt(), pad, (8 * density).toInt())
        }

        val descView = android.widget.TextView(this).apply {
            text = "LiveSub 永久免费开源、无广告无后台。如果它帮你听懂了一场外语直播，欢迎微信扫码请作者喝杯咖啡（也可帮我攒 \$99 苹果开发者年费，早日上线苹果公证与 iOS 版！）"
            setTextColor(Color.parseColor("#52525B"))
            textSize = 12.5f
            setLineSpacing(4f, 1.0f)
        }
        container.addView(descView)

        val qrImage = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.img_wechat_tip)
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            layoutParams = android.widget.LinearLayout.LayoutParams(qrSize, qrSize).apply {
                topMargin = (14 * density).toInt()
            }
        }
        container.addView(qrImage)

        val hintView = android.widget.TextView(this).apply {
            text = "可点下方按钮保存图片，再到微信扫一扫相册识别"
            setTextColor(Color.parseColor("#A1A1AA"))
            textSize = 11f
            layoutParams = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (8 * density).toInt()
            }
        }
        container.addView(hintView)

        AlertDialog.Builder(this)
            .setTitle("请 Magnus 喝杯咖啡")
            .setView(container)
            .setPositiveButton("保存赞赏码到相册") { _, _ ->
                saveWeChatQrToGallery()
            }
            .setNegativeButton("关闭", null)
            .show()
    }

    private fun saveWeChatQrToGallery() {
        try {
            val bitmap = android.graphics.BitmapFactory.decodeResource(resources, R.drawable.img_wechat_tip)
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "LiveSub_WeChat_Tip.jpg")
                put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES + "/LiveSub")
                }
            }
            val uri = contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                contentResolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, out)
                }
                Toast.makeText(this, "已保存到相册（Pictures/LiveSub），打开微信扫一扫即可", Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(this, "保存失败，可直接截屏后用微信扫码", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(this, "保存失败，可直接截屏后用微信扫码", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showFirstTimeEngineDialog() {
        val en = prefs.isEnglishUi
        AlertDialog.Builder(this)
            .setTitle(if (en) "Welcome to LiveSub" else "欢迎使用 LiveSub")
            .setMessage(
                if (en) {
                    "No model configured yet. Would you like to download a 100% free offline model (includes offline translation pack), or configure your own cloud API key?"
                } else {
                    "当前尚未安装模型。推荐一键下载 0 元本地离线模型（自动配齐离线翻译语言包，开播即刻出字），或配置您自己的云端 API Key。"
                }
            )
            .setPositiveButton(if (en) "Free Local Model ›" else "去下载免费本地模型 ›") { _, _ ->
                prefs.selectedProvider = ApiProvider.LOCAL_FREE
                selectProviderChip(ApiProvider.LOCAL_FREE)
                refreshProviderFields(ApiProvider.LOCAL_FREE)
                openEngineSettings()
            }
            .setNegativeButton(if (en) "Cloud API Key" else "配置云端 API Key") { _, _ ->
                if (prefs.selectedProvider == ApiProvider.LOCAL_FREE) {
                    prefs.selectedProvider = ApiProvider.DEEPSEEK
                    selectProviderChip(ApiProvider.DEEPSEEK)
                    refreshProviderFields(ApiProvider.DEEPSEEK)
                }
                openEngineSettings()
            }
            .show()
    }

    private fun startWorkflow() {
        val en = prefs.isEnglishUi
        val provider = prefs.selectedProvider
        if (provider == ApiProvider.LOCAL_FREE) {
            val selectedModel = LocalModelCatalog.findById(prefs.selectedLocalModelId)
            if (!localModelManager.isDownloaded(selectedModel)) {
                showFirstTimeEngineDialog()
                return
            }
            if (prefs.localHybridUseCloudTranslate && AiTranslationClient.fromHybridSelection(prefs) == null) {
                val chosen = prefs.hybridCloudProvider
                Toast.makeText(
                    this,
                    if (en) "Hybrid mode requires ${chosen.label(true)} API Key" else "混合润色已指定 ${chosen.label(false)}，请先在设置中填写其 API Key",
                    Toast.LENGTH_LONG
                ).show()
                openEngineSettings()
                return
            }
        } else {
            if (prefs.apiKey.isBlank()) {
                showFirstTimeEngineDialog()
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
                openEngineSettings()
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
        binding.root.postDelayed({ updateOrbAndEngineStatus() }, 300)
    }

    private fun stopCaptureService() {
        val serviceIntent = Intent(this, CaptureService::class.java).apply {
            action = CaptureService.ACTION_STOP
        }
        startService(serviceIntent)
        binding.root.postDelayed({ updateOrbAndEngineStatus() }, 300)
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

        // 1. 新版本更新提示横幅（若配置了 apk_url 则在应用内直接下载并调起覆盖安装！）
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
            if (!isDownloadingApkUpdate) {
                binding.tvUpdateAction.text = if (en) "Update ›" else "立即更新 ›"
            }
            binding.cardUpdateBanner.setOnClickListener {
                showUpdateChangelogDialog(config)
            }
        } else {
            binding.cardUpdateBanner.visibility = View.GONE
        }

        // 2. 设置页预留云控原生推荐位卡片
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

    private fun showUpdateChangelogDialog(config: RemoteAppConfig) {
        if (isDownloadingApkUpdate) return
        val existing = readyUpdateApkFile
        if (existing != null && existing.exists() && existing.length() > 1024L * 1024L) {
            handleUpdateBannerClick(config)
            return
        }
        val en = prefs.isEnglishUi
        val rawNote = if (en) config.updateNoteEn.ifBlank { config.updateNoteZh } else config.updateNoteZh
        val message = if (rawNote.isBlank()) {
            if (en) "A newer version of LiveSub is ready to install." else "LiveSub 新版本已就绪，点击立即更新即可覆盖安装。"
        } else {
            rawNote
        }
        AlertDialog.Builder(this)
            .setTitle(if (en) "What's New in v${config.latestVersionName}" else "发现新版本 v${config.latestVersionName}")
            .setMessage(message)
            .setPositiveButton(if (en) "Update Now" else "立即更新") { _, _ ->
                handleUpdateBannerClick(config)
            }
            .setNegativeButton(if (en) "Later" else "稍后", null)
            .show()
    }

    private fun handleUpdateBannerClick(config: RemoteAppConfig) {
        if (isDownloadingApkUpdate) return
        val en = prefs.isEnglishUi

        val existing = readyUpdateApkFile
        if (existing != null && existing.exists() && existing.length() > 1024L * 1024L) {
            try {
                remoteConfigManager.installApk(existing)
                return
            } catch (_: Exception) {
            }
        }

        // 若未填直链 APK 地址，兜底打开网页
        if (config.apkUrl.isBlank()) {
            openExternalUrl(config.updateUrl)
            return
        }

        isDownloadingApkUpdate = true
        binding.progressUpdateDownload.visibility = View.VISIBLE
        binding.progressUpdateDownload.progress = 0
        binding.tvUpdateAction.text = "0%"

        uiScope.launch {
            val res = remoteConfigManager.downloadUpdateApk(config.apkUrl) { pct ->
                runOnUiThread {
                    binding.progressUpdateDownload.progress = pct
                    binding.tvUpdateAction.text = "$pct%"
                }
            }
            isDownloadingApkUpdate = false
            res.onSuccess { apkFile ->
                readyUpdateApkFile = apkFile
                binding.tvUpdateAction.text = if (en) "Install" else "安装"
                try {
                    remoteConfigManager.installApk(apkFile)
                } catch (e: Exception) {
                    openExternalUrl(config.updateUrl)
                }
            }.onFailure {
                binding.progressUpdateDownload.visibility = View.GONE
                binding.tvUpdateAction.text = if (en) "Update ›" else "立即更新 ›"
                // 下载异常时自动回退打开更新页
                openExternalUrl(config.updateUrl)
            }
        }
    }

    private fun openExternalUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(this, url, Toast.LENGTH_SHORT).show()
        }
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
