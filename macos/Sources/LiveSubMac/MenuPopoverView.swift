import SwiftUI
import AppKit

enum MacTab: Int {
    case home = 0
    case notes = 1
    case settings = 2
}

@MainActor
final class PopoverUIState: ObservableObject {
    static let shared = PopoverUIState()
    @Published var selectedTab: MacTab = .home
    @Published var selectedNote: NoteSession? = nil
    @Published var copiedToast: Bool = false
    @Published var showWeChatTip: Bool = false
    @Published var showEnginesSection: Bool = false
    @Published var showHybridSection: Bool = false
    @Published var showAppearanceSection: Bool = false
    @Published var showAboutSection: Bool = false
}

/// 顶部菜单栏弹出的极简 Grok 黑白控制面板（4-Tab + 中央大圆钮 + 极简折叠）
struct MenuPopoverView: View {
    @ObservedObject var settings = AppSettings.shared
    @ObservedObject var engine = LiveCaptureEngine.shared
    @ObservedObject var notes = NotesStore.shared
    @ObservedObject var ui = PopoverUIState.shared
    @ObservedObject var updater = MacUpdateManager.shared
    @ObservedObject var tinyModels = TinyAsrModelManager.shared

    private let bgSurface = Color(red: 247/255, green: 247/255, blue: 248/255)
    private let obsidian = Color(red: 9/255, green: 9/255, blue: 11/255)
    private let borderSubtle = Color(red: 228/255, green: 228/255, blue: 231/255)

    var body: some View {
        let en = settings.isEnglishUi

        VStack(spacing: 0) {
            ZStack {
                bgSurface.ignoresSafeArea()

                switch ui.selectedTab {
                case .home:
                    homeTab(en: en)
                case .notes:
                    notesTab(en: en)
                case .settings:
                    settingsTab(en: en)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)

            Divider()

            // 底部 3-Tab 纯黑勾勒极简导航栏（主页 · 笔记 · 设置）
            HStack(spacing: 0) {
                navItem(tab: .home, outline: "house", solid: "house.fill", title: en ? "Home" : "主页")
                navItem(tab: .notes, outline: "bookmark", solid: "bookmark.fill", title: en ? "Notes" : "笔记")
                navItem(tab: .settings, outline: "gearshape", solid: "gearshape.fill", title: en ? "Settings" : "设置")
            }
            .frame(height: 58)
            .background(Color.white)
        }
        .frame(width: 356, height: 520)
        .preferredColorScheme(.light)
    }

    private func navItem(tab: MacTab, outline: String, solid: String, title: String) -> some View {
        let active = (ui.selectedTab == tab)
        return Button(action: {
            ui.selectedNote = nil
            ui.selectedTab = tab
        }) {
            VStack(spacing: 3) {
                ZStack {
                    if active {
                        Capsule()
                            .fill(Color(red: 244/255, green: 244/255, blue: 245/255))
                            .frame(width: 48, height: 26)
                    }
                    Image(systemName: active ? solid : outline)
                        .font(.system(size: 16, weight: active ? .bold : .medium))
                        .foregroundColor(obsidian)
                }
                Text(title)
                    .font(.system(size: 10.5, weight: active ? .bold : .medium))
                    .foregroundColor(obsidian)
            }
            .frame(maxWidth: .infinity)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    // ==================== TAB 1: 极简单按钮主页 ====================
    private func homeTab(en: Bool) -> some View {
        ZStack {
            if settings.christmasSnowEnabled {
                SnowfallCanvasView(isDarkBackground: false, count: 30)
            }

            VStack {
                HStack {
                    Text("LiveSub")
                        .font(.system(size: 21, weight: .heavy))
                        .foregroundColor(obsidian)

                    Text("Mac")
                        .font(.system(size: 10, weight: .bold))
                        .foregroundColor(obsidian)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(Color.white)
                        .overlay(RoundedRectangle(cornerRadius: 6).stroke(borderSubtle, lineWidth: 1))
                        .cornerRadius(6)

                    Spacer()

                    Button(action: { settings.isEnglishUi.toggle() }) {
                        HStack(spacing: 4) {
                            Image(systemName: "globe")
                                .font(.system(size: 11))
                            Text(en ? "中文" : "EN")
                                .font(.system(size: 11, weight: .bold))
                        }
                        .foregroundColor(obsidian)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .background(Color.white)
                        .overlay(Capsule().stroke(borderSubtle, lineWidth: 1))
                        .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }
                .padding(.horizontal, 16)
                .padding(.top, 14)

                // 远程自动检测新版本提示横幅（有新版本时显现）
                if let upd = updater.availableUpdate {
                    Button(action: { updater.presentUpdateDialog() }) {
                        HStack(spacing: 8) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(en ? "New Version v\(upd.latestVersionName)" : "发现新版本 v\(upd.latestVersionName)")
                                    .font(.system(size: 12, weight: .bold))
                                    .foregroundColor(obsidian)
                                let note = en ? (upd.noteEn.isEmpty ? upd.noteZh : upd.noteEn) : upd.noteZh
                                if !note.isEmpty {
                                    Text(note)
                                        .font(.system(size: 10.5))
                                        .foregroundColor(.secondary)
                                        .lineLimit(1)
                                }
                            }
                            Spacer()
                            Text(en ? "Update ›" : "更新 ›")
                                .font(.system(size: 10.5, weight: .bold))
                                .foregroundColor(.white)
                                .padding(.horizontal, 9)
                                .padding(.vertical, 4)
                                .background(obsidian)
                                .cornerRadius(7)
                        }
                        .padding(.horizontal, 12)
                        .padding(.vertical, 9)
                        .background(Color.white)
                        .overlay(RoundedRectangle(cornerRadius: 14).stroke(obsidian, lineWidth: 1.3))
                        .cornerRadius(14)
                    }
                    .buttonStyle(.plain)
                    .padding(.horizontal, 16)
                    .padding(.top, 8)
                }

                Spacer()

                // 中央呼吸感大黑圆钮
                ZStack {
                    Circle()
                        .fill(Color.white)
                        .frame(width: 176, height: 176)
                        .overlay(
                            Circle()
                                .stroke(engine.isRunning ? Color(red: 16/255, green: 185/255, blue: 129/255).opacity(0.6) : borderSubtle, lineWidth: engine.isRunning ? 2 : 1)
                        )
                        .shadow(color: Color.black.opacity(0.08), radius: 16, y: 8)

                    Button(action: {
                        if engine.isRunning {
                            engine.stop()
                            OverlayPanelController.shared.hide()
                        } else {
                            OverlayPanelController.shared.show()
                            Task { await engine.start() }
                        }
                    }) {
                        VStack(spacing: 8) {
                            Image(systemName: "waveform")
                                .font(.system(size: 28, weight: .semibold))
                                .foregroundColor(.white)
                            Text(engine.isRunning ? (en ? "Tap to Stop" : "点击停止") : (en ? "Tap to Start" : "点击启动"))
                                .font(.system(size: 14, weight: .bold))
                                .foregroundColor(.white)
                            Text(engine.isRunning ? (en ? "● Listening" : "● 正在聆听") : (en ? "● Ready" : "● 已就绪"))
                                .font(.system(size: 11, weight: .medium))
                                .foregroundColor(engine.isRunning ? Color(red: 16/255, green: 185/255, blue: 129/255) : Color(white: 0.65))
                        }
                        .frame(width: 148, height: 148)
                        .background(
                            LinearGradient(
                                colors: [Color(red: 39/255, green: 39/255, blue: 42/255), obsidian],
                                startPoint: .topLeading,
                                endPoint: .bottomTrailing
                            )
                        )
                        .clipShape(Circle())
                        .shadow(color: Color.black.opacity(0.24), radius: 12, y: 6)
                    }
                    .buttonStyle(.plain)
                }

                // 当前引擎胶囊（点击直达设置并自动展开引擎配置）
                Button(action: {
                    ui.showEnginesSection = true
                    ui.selectedTab = .settings
                }) {
                    HStack(spacing: 6) {
                        Text(settings.engineDisplayName)
                            .font(.system(size: 12.5, weight: .bold))
                            .foregroundColor(obsidian)
                        Text("›")
                            .font(.system(size: 14))
                            .foregroundColor(.gray)
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 7)
                    .background(Color.white)
                    .overlay(Capsule().stroke(borderSubtle, lineWidth: 1))
                    .clipShape(Capsule())
                }
                .buttonStyle(.plain)
                .padding(.top, 22)

                Text(en ? "Tap Start to capture system audio · Switch engine above" : "点击大圆钮直接内录 · 点上方胶囊可切换离线引擎")
                    .font(.system(size: 10.5))
                    .foregroundColor(.secondary)
                    .padding(.top, 8)

                if let err = engine.errorMessage, !err.isEmpty {
                    Text(err)
                        .font(.system(size: 11))
                        .foregroundColor(.red)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 18)
                        .padding(.top, 8)
                }

                Spacer()
            }
        }
    }

    // ==================== 引擎配置折叠块（收进设置页） ====================
    private func enginesAccordionCard(en: Bool) -> some View {
        let isTiny = (settings.asrEngine == .tinyAsr)
        let tinyReady = tinyModels.isReady(for: settings.sourceSpeechLang)

        return VStack(alignment: .leading, spacing: 10) {
            Button(action: {
                withAnimation(.easeInOut(duration: 0.18)) { ui.showEnginesSection.toggle() }
            }) {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(en ? "Speech & AI Engines" : "语音与翻译引擎")
                            .font(.system(size: 13, weight: .bold))
                            .foregroundColor(obsidian)
                        Text(settings.engineDisplayName)
                            .font(.system(size: 11))
                            .foregroundColor(.secondary)
                    }
                    Spacer()
                    Image(systemName: ui.showEnginesSection ? "chevron.up" : "chevron.down")
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundColor(.gray)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            if ui.showEnginesSection {
                Divider()
                HStack(spacing: 6) {
                    enginePill(
                        title: en ? "Apple Neural" : "Apple 神经引擎",
                        badge: en ? "Default" : "默认内置",
                        active: !isTiny
                    ) { settings.asrEngine = .appleNeural }

                    enginePill(
                        title: "TinyASR · 30MB",
                        badge: en ? "Offline" : "超轻离线",
                        active: isTiny
                    ) { settings.asrEngine = .tinyAsr }
                }

                HStack {
                    Text(en ? "Spoken Language" : "原声语种")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundColor(obsidian)
                    Spacer()
                    Picker("", selection: $settings.sourceSpeechLang) {
                        ForEach(SourceSpeechLang.allCases) { lang in
                            Text(lang.label(en)).tag(lang)
                        }
                    }
                    .labelsHidden()
                    .frame(width: 150)
                }

                if isTiny {
                    if tinyModels.isDownloading {
                        VStack(alignment: .leading, spacing: 5) {
                            ProgressView(value: tinyModels.downloadProgress)
                                .tint(obsidian)
                            Text(tinyModels.downloadStatus)
                                .font(.system(size: 11))
                                .foregroundColor(.secondary)
                        }
                    } else if tinyReady {
                        HStack {
                            Text(en ? "✓ \(settings.sourceSpeechLang.tinyAsrModelPackName) Ready" : "✓ \(settings.sourceSpeechLang.tinyAsrModelPackName) 已就绪")
                                .font(.system(size: 11.5, weight: .semibold))
                                .foregroundColor(Color(red: 16/255, green: 185/255, blue: 129/255))
                            Spacer()
                            Button(en ? "Delete" : "删除") {
                                tinyModels.deleteModel(for: settings.sourceSpeechLang)
                            }
                            .font(.system(size: 11))
                            .foregroundColor(.secondary)
                            .buttonStyle(.plain)
                        }
                    } else {
                        HStack(spacing: 8) {
                            Text(en ? "Offline streaming (\(settings.sourceSpeechLang.tinyAsrSizeLabel))" : "离线流式模型（\(settings.sourceSpeechLang.tinyAsrSizeLabel)）")
                                .font(.system(size: 11))
                                .foregroundColor(.secondary)
                            Spacer()
                            Button(action: {
                                Task { _ = await tinyModels.downloadModel(for: settings.sourceSpeechLang, isEnglishUi: en) }
                            }) {
                                Text(en ? "Download" : "一键下载")
                                    .font(.system(size: 11, weight: .bold))
                                    .foregroundColor(.white)
                                    .padding(.horizontal, 11)
                                    .padding(.vertical, 5)
                                    .background(obsidian)
                                    .clipShape(Capsule())
                            }
                            .buttonStyle(.plain)
                        }
                        if let err = tinyModels.lastError, !err.isEmpty {
                            Text(err)
                                .font(.system(size: 10.5))
                                .foregroundColor(.red)
                        }
                    }
                } else {
                    Text(en ? "Built-in Apple Silicon ASR · 0 MB extra download" : "Apple 芯片系统内置 · 0 MB 免下载即用")
                        .font(.system(size: 11))
                        .foregroundColor(.secondary)
                }

                Divider()

                Toggle(en ? "Cloud AI Polish (BYOK)" : "云端大模型润色（可选）", isOn: $settings.hybridCloudPolish)
                    .font(.system(size: 12, weight: .semibold))
                    .toggleStyle(.switch)

                if settings.hybridCloudPolish {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 6) {
                            ForEach(CloudProvider.allCases) { p in
                                Button(action: { settings.switchCloudProvider(p) }) {
                                    Text(p.displayName)
                                        .font(.system(size: 11, weight: .bold))
                                        .lineLimit(1)
                                        .fixedSize(horizontal: true, vertical: false)
                                        .foregroundColor(settings.cloudProvider == p ? .white : obsidian)
                                        .padding(.horizontal, 10)
                                        .padding(.vertical, 5)
                                        .background(settings.cloudProvider == p ? obsidian : Color(red: 244/255, green: 244/255, blue: 245/255))
                                        .clipShape(Capsule())
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }

                    SecureField("\(settings.cloudProvider.displayName) API Key", text: $settings.apiKey)
                        .textFieldStyle(.roundedBorder)
                        .font(.system(size: 12))

                    TextField("Base URL", text: $settings.baseUrl)
                        .textFieldStyle(.roundedBorder)
                        .font(.system(size: 12))

                    TextField(en ? "Model Name" : "模型名称", text: $settings.modelName)
                        .textFieldStyle(.roundedBorder)
                        .font(.system(size: 12))
                }
            }
        }
        .padding(14)
        .background(Color.white)
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(borderSubtle, lineWidth: 1))
        .cornerRadius(16)
    }

    private func enginePill(title: String, badge: String, active: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 3) {
                HStack {
                    Text(badge)
                        .font(.system(size: 9.5, weight: .bold))
                        .foregroundColor(active ? obsidian : .secondary)
                        .padding(.horizontal, 6)
                        .padding(.vertical, 1.5)
                        .background(active ? Color.white : Color(red: 244/255, green: 244/255, blue: 245/255))
                        .cornerRadius(5)
                    Spacer()
                }
                Text(title)
                    .font(.system(size: 12, weight: .bold))
                    .foregroundColor(active ? .white : obsidian)
                    .lineLimit(1)
            }
            .padding(10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(active ? obsidian : bgSurface)
            .overlay(RoundedRectangle(cornerRadius: 12).stroke(active ? obsidian : borderSubtle, lineWidth: 1))
            .cornerRadius(12)
        }
        .buttonStyle(.plain)
    }

    // ==================== TAB 3: 笔记 ====================
    private func notesTab(en: Bool) -> some View {
        Group {
            if let note = ui.selectedNote {
                VStack(spacing: 0) {
                    HStack {
                        Button(action: { ui.selectedNote = nil }) {
                            Image(systemName: "chevron.left")
                                .font(.system(size: 14, weight: .bold))
                                .foregroundColor(obsidian)
                        }
                        .buttonStyle(.plain)

                        Text(note.title)
                            .font(.system(size: 14, weight: .bold))
                            .lineLimit(1)

                        Spacer()

                        Button(action: {
                            NSPasteboard.general.clearContents()
                            NSPasteboard.general.setString(notes.exportText(for: note), forType: .string)
                            ui.copiedToast = true
                            DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) { ui.copiedToast = false }
                        }) {
                            Text(ui.copiedToast ? (en ? "Copied ✓" : "已复制 ✓") : (en ? "Copy All" : "复制全文"))
                                .font(.system(size: 11, weight: .bold))
                                .foregroundColor(.white)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 4)
                                .background(obsidian)
                                .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(12)
                    .background(Color.white)

                    Divider()

                    ScrollView {
                        VStack(alignment: .leading, spacing: 8) {
                            ForEach(note.entries) { entry in
                                VStack(alignment: .leading, spacing: 4) {
                                    Text(entry.translated)
                                        .font(.system(size: 13.5, weight: .bold))
                                        .foregroundColor(obsidian)
                                    Text(entry.original)
                                        .font(.system(size: 11.5))
                                        .foregroundColor(.secondary)
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(10)
                                .background(Color.white)
                                .overlay(RoundedRectangle(cornerRadius: 12).stroke(borderSubtle, lineWidth: 1))
                                .cornerRadius(12)
                            }
                        }
                        .padding(12)
                    }
                }
            } else {
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        Text(en ? "Bilingual Notes" : "双语历史笔记")
                            .font(.system(size: 19, weight: .heavy))
                            .foregroundColor(obsidian)
                        Spacer()
                        Text(en ? "\(notes.sessions.count) notes" : "\(notes.sessions.count) 篇")
                            .font(.system(size: 11, weight: .bold))
                            .padding(.horizontal, 8)
                            .padding(.vertical, 3)
                            .background(Color.white)
                            .overlay(RoundedRectangle(cornerRadius: 7).stroke(borderSubtle, lineWidth: 1))
                            .cornerRadius(7)
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 14)

                    if notes.sessions.isEmpty {
                        Spacer()
                        VStack(spacing: 6) {
                            Text(en ? "No Stream Notes Yet" : "暂无直播笔记")
                                .font(.system(size: 14, weight: .bold))
                                .foregroundColor(obsidian)
                            Text(en ? "Every translated line will be saved here locally." : "开启悬浮字幕后，每句双语翻译都会自动保存在本地")
                                .font(.system(size: 11.5))
                                .foregroundColor(.secondary)
                                .multilineTextAlignment(.center)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.horizontal, 24)
                        Spacer()
                    } else {
                        ScrollView {
                            VStack(spacing: 6) {
                                ForEach(notes.sessions) { session in
                                    Button(action: { ui.selectedNote = session }) {
                                        HStack(spacing: 8) {
                                            VStack(alignment: .leading, spacing: 2) {
                                                Text(session.title)
                                                    .font(.system(size: 13, weight: .bold))
                                                    .foregroundColor(obsidian)
                                                    .lineLimit(1)
                                                Text("\(session.engine) · \(en ? "\(session.entries.count) lines" : "共 \(session.entries.count) 句")")
                                                    .font(.system(size: 10.5))
                                                    .foregroundColor(.secondary)
                                                    .lineLimit(1)
                                            }
                                            Spacer()
                                            Button(action: { notes.deleteSession(session.id) }) {
                                                Image(systemName: "trash")
                                                    .font(.system(size: 11))
                                                    .foregroundColor(.gray)
                                            }
                                            .buttonStyle(.plain)
                                            Image(systemName: "chevron.right")
                                                .font(.system(size: 10.5, weight: .semibold))
                                                .foregroundColor(.gray)
                                        }
                                        .padding(.horizontal, 12)
                                        .padding(.vertical, 10)
                                        .background(Color.white)
                                        .overlay(RoundedRectangle(cornerRadius: 12).stroke(borderSubtle, lineWidth: 1))
                                        .cornerRadius(12)
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                            .padding(.horizontal, 16)
                            .padding(.bottom, 14)
                        }
                    }
                }
            }
        }
    }

    // ==================== TAB 3: 设置（引擎 + 偏好 + 外观 + 关于 极简折叠版） ====================
    private func settingsTab(en: Bool) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 10) {
                Text(en ? "Settings" : "设置")
                    .font(.system(size: 18, weight: .heavy))
                    .foregroundColor(obsidian)

                // 1. 语音与翻译引擎（默认收起，点主页胶囊自动展开）
                enginesAccordionCard(en: en)

                // 2. 核心偏好卡片（始终露出）
                VStack(alignment: .leading, spacing: 10) {
                    Picker(en ? "Audio Source" : "音源捕获", selection: $settings.audioSource) {
                        ForEach(AudioSourceMode.allCases, id: \.self) { m in
                            Text(m.label(en)).tag(m)
                        }
                    }
                    .font(.system(size: 12.5, weight: .semibold))

                    Divider()

                    Picker(en ? "Translate To" : "目标语言", selection: $settings.targetLang) {
                        ForEach(TargetLang.allCases) { lang in
                            Text(lang.label(en)).tag(lang)
                        }
                    }
                    .font(.system(size: 12.5, weight: .semibold))

                    Divider()

                    Toggle(en ? "Bilingual Subtitles" : "双语显示（原文 + 译文）", isOn: $settings.bilingual)
                        .font(.system(size: 12.5, weight: .semibold))
                        .toggleStyle(.switch)
                }
                .padding(14)
                .background(Color.white)
                .overlay(RoundedRectangle(cornerRadius: 16).stroke(borderSubtle, lineWidth: 1))
                .cornerRadius(16)

                // 可折叠：浮窗外观与特效（默认收起）
                VStack(alignment: .leading, spacing: 10) {
                    Button(action: {
                        withAnimation(.easeInOut(duration: 0.18)) { ui.showAppearanceSection.toggle() }
                    }) {
                        HStack {
                            Text(en ? "Overlay Style & Effects" : "浮窗外观与特效")
                                .font(.system(size: 13, weight: .bold))
                                .foregroundColor(obsidian)
                            Spacer()
                            Text("\(Int(settings.fontSize))pt · \(Int(settings.opacityPercent))%")
                                .font(.system(size: 11))
                                .foregroundColor(.secondary)
                            Image(systemName: ui.showAppearanceSection ? "chevron.up" : "chevron.down")
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundColor(.gray)
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)

                    if ui.showAppearanceSection {
                        Divider()
                        HStack {
                            Text(en ? "Font Size" : "字幕字号").font(.system(size: 12, weight: .semibold))
                            Spacer()
                            Text("\(Int(settings.fontSize)) pt").font(.system(size: 12, weight: .bold))
                        }
                        Slider(value: $settings.fontSize, in: 13...28, step: 1)

                        HStack {
                            Text(en ? "Background Opacity" : "浮窗不透明度").font(.system(size: 12, weight: .semibold))
                            Spacer()
                            Text("\(Int(settings.opacityPercent)) %").font(.system(size: 12, weight: .bold))
                        }
                        Slider(value: $settings.opacityPercent, in: 30...95, step: 5)

                        Divider()

                        Toggle(en ? "❄️ Christmas Snowfall" : "❄️ 圣诞雪花氛围", isOn: $settings.christmasSnowEnabled)
                            .font(.system(size: 12, weight: .semibold))
                            .toggleStyle(.switch)
                    }
                }
                .padding(14)
                .background(Color.white)
                .overlay(RoundedRectangle(cornerRadius: 16).stroke(borderSubtle, lineWidth: 1))
                .cornerRadius(16)

                // 可折叠：关于与更新（默认收起）
                VStack(alignment: .leading, spacing: 10) {
                    Button(action: {
                        withAnimation(.easeInOut(duration: 0.18)) { ui.showAboutSection.toggle() }
                    }) {
                        HStack {
                            Text("LiveSub for Mac v5.2.0")
                                .font(.system(size: 13, weight: .bold))
                                .foregroundColor(obsidian)
                            Spacer()
                            if updater.availableUpdate != nil {
                                Text(en ? "Update" : "有更新")
                                    .font(.system(size: 10, weight: .bold))
                                    .foregroundColor(.white)
                                    .padding(.horizontal, 6)
                                    .padding(.vertical, 2)
                                    .background(obsidian)
                                    .cornerRadius(5)
                            }
                            Image(systemName: ui.showAboutSection ? "chevron.up" : "chevron.down")
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundColor(.gray)
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)

                    if ui.showAboutSection {
                        Divider()
                        VStack(spacing: 8) {
                            Text(en ? "100% Open Source · Data Stored Locally" : "完全开源 · 密钥与双语笔记仅存本地")
                                .font(.system(size: 11))
                                .foregroundColor(.secondary)

                            HStack(spacing: 10) {
                                Button("𝕏 @MagNornsX") {
                                    if let u = URL(string: "https://x.com/MagNornsX") { NSWorkspace.shared.open(u) }
                                }
                                .font(.system(size: 11.5, weight: .bold))
                                .buttonStyle(.bordered)

                                Button("GitHub · LiveSub") {
                                    if let u = URL(string: "https://github.com/MagNorns/LiveSub") { NSWorkspace.shared.open(u) }
                                }
                                .font(.system(size: 11.5, weight: .bold))
                                .buttonStyle(.bordered)
                            }

                            if !en {
                                Button(ui.showWeChatTip ? "收起赞赏码" : "请作者喝杯咖啡") {
                                    withAnimation(.easeInOut(duration: 0.2)) { ui.showWeChatTip.toggle() }
                                }
                                .font(.system(size: 11.5, weight: .bold))
                                .buttonStyle(.bordered)

                                if ui.showWeChatTip {
                                    VStack(spacing: 8) {
                                        Text("LiveSub 永久开源免费、无广告无后台。欢迎微信扫码请作者喝杯咖啡！")
                                            .font(.system(size: 11))
                                            .foregroundColor(.secondary)
                                            .multilineTextAlignment(.center)
                                        if let qrUrl = Bundle.main.url(forResource: "wechat_tip", withExtension: "jpg"),
                                           let nsImg = NSImage(contentsOf: qrUrl) {
                                            Image(nsImage: nsImg)
                                                .resizable()
                                                .interpolation(.high)
                                                .scaledToFit()
                                                .frame(width: 168, height: 168)
                                                .cornerRadius(12)
                                        }
                                    }
                                    .padding(10)
                                    .background(bgSurface)
                                    .cornerRadius(12)
                                }
                            }

                            HStack(spacing: 8) {
                                Button(updater.isChecking ? (en ? "Checking..." : "检查中...") : (en ? "Check Update" : "检查更新")) {
                                    updater.checkForUpdates(manual: true)
                                }
                                .font(.system(size: 11, weight: .semibold))
                                .buttonStyle(.bordered)
                                .disabled(updater.isChecking)

                                Button(en ? "Quit LiveSub" : "退出 LiveSub") {
                                    LiveCaptureEngine.shared.stop()
                                    NSApp.terminate(nil)
                                }
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundColor(.red)
                                .buttonStyle(.bordered)
                            }

                            if let msg = updater.checkMessage {
                                if updater.availableUpdate != nil {
                                    Button(action: { updater.presentUpdateDialog() }) {
                                        Text("\(msg)  ›")
                                            .font(.system(size: 11, weight: .bold))
                                            .foregroundColor(obsidian)
                                            .underline()
                                    }
                                    .buttonStyle(.plain)
                                } else {
                                    Text(msg)
                                        .font(.system(size: 10.5))
                                        .foregroundColor(.secondary)
                                }
                            }
                        }
                        .frame(maxWidth: .infinity)
                    }
                }
                .padding(14)
                .background(Color.white)
                .overlay(RoundedRectangle(cornerRadius: 16).stroke(borderSubtle, lineWidth: 1))
                .cornerRadius(16)
            }
            .padding(16)
        }
    }
}
