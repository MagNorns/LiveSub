import AppKit
import SwiftUI

/// 支持非激活态原生拖动与缩放的浮窗 Panel
final class DraggableSubtitlePanel: NSPanel {
    override var canBecomeKey: Bool { true }
    override var canBecomeMain: Bool { false }
}

/// 原生 AppKit 窗口拖动区域（调用系统 performDrag，120Hz 丝滑无抖动）
struct NativeWindowDragArea: NSViewRepresentable {
    func makeNSView(context: Context) -> NSView {
        DragCatcherView()
    }
    func updateNSView(_ nsView: NSView, context: Context) {}

    private final class DragCatcherView: NSView {
        override var mouseDownCanMoveWindow: Bool { true }
        override func mouseDown(with event: NSEvent) {
            window?.performDrag(with: event)
        }
    }
}

/// 原生无边框置顶电影级横条悬浮字幕窗口（不抢键盘焦点、跨全屏空间置顶、支持任意拖动与边缘缩放）
@MainActor
final class OverlayPanelController {
    static let shared = OverlayPanelController()

    private var panel: NSPanel?

    func show() {
        if let existing = panel {
            existing.orderFrontRegardless()
            return
        }

        let screenFrame = NSScreen.main?.visibleFrame ?? NSRect(x: 0, y: 0, width: 1440, height: 900)
        let width: CGFloat = 680
        let height: CGFloat = 176
        let originX = screenFrame.midX - width / 2
        let originY = screenFrame.minY + 64

        let p = DraggableSubtitlePanel(
            contentRect: NSRect(x: originX, y: originY, width: width, height: height),
            styleMask: [.borderless, .nonactivatingPanel, .resizable],
            backing: .buffered,
            defer: false
        )
        p.level = .floating
        p.isFloatingPanel = true
        p.collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary]
        p.isOpaque = false
        p.backgroundColor = .clear
        p.hasShadow = true
        p.isMovableByWindowBackground = true
        p.minSize = NSSize(width: 360, height: 120)
        p.maxSize = NSSize(width: 1100, height: 520)

        let hosting = NSHostingView(rootView: FloatingSubtitleView(onClose: {
            LiveCaptureEngine.shared.stop()
            OverlayPanelController.shared.hide()
        }))
        hosting.wantsLayer = true
        hosting.layer?.backgroundColor = NSColor.clear.cgColor
        p.contentView = hosting

        p.orderFrontRegardless()
        self.panel = p
    }

    func hide() {
        panel?.orderOut(nil)
        panel = nil
    }
}

struct FloatingSubtitleView: View {
    @ObservedObject var engine = LiveCaptureEngine.shared
    @ObservedObject var settings = AppSettings.shared
    let onClose: () -> Void

    var body: some View {
        let opacity = max(0.25, min(0.95, settings.opacityPercent / 100.0))
        let en = settings.isEnglishUi

        ZStack {
            // 曜石黑半透底 + 极细冰雪描边
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(Color(red: 9/255, green: 9/255, blue: 11/255).opacity(opacity))
                .overlay(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .stroke(Color.white.opacity(settings.christmasSnowEnabled ? 0.24 : 0.14), lineWidth: 1)
                )

            // 整窗底层原生拖动捕获层（点按非按钮区域均可直接拖移窗口）
            NativeWindowDragArea()

            // 圣诞雪花柔和背景层
            if settings.christmasSnowEnabled {
                SnowfallCanvasView(isDarkBackground: true, count: 26)
                    .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
            }

            VStack(alignment: .leading, spacing: 6) {
                // 顶栏：按住顶栏任意空白/文字均可拖动，右侧为关闭按钮
                ZStack {
                    NativeWindowDragArea()
                        .frame(height: 24)
                    HStack(spacing: 6) {
                        Circle()
                            .fill(engine.isPaused ? Color.orange : Color(red: 16/255, green: 185/255, blue: 129/255))
                            .frame(width: 7, height: 7)

                        Text("\(settings.engineDisplayName) · \(engine.statusText)")
                            .font(.system(size: 11.5, weight: .semibold))
                            .foregroundColor(Color(white: 0.82))
                            .lineLimit(1)
                            .allowsHitTesting(false)

                        Spacer()

                        Button(action: onClose) {
                            Image(systemName: "xmark")
                                .font(.system(size: 11, weight: .bold))
                                .foregroundColor(Color(white: 0.78))
                                .frame(width: 22, height: 22)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                }

                // 中间可滚动历史字幕区（滚轮回看历史，空白处可拖移）
                ScrollViewReader { proxy in
                    ScrollView(.vertical, showsIndicators: false) {
                        VStack(alignment: .leading, spacing: 8) {
                            if engine.subtitles.isEmpty && engine.liveInterimText.isEmpty {
                                Text(en ? "Listening for live speech... (Play YouTube / X Space / Zoom)" : "等待语音输入…（播放 YouTube / X Space / 播客即可秒出字幕）")
                                    .font(.system(size: settings.fontSize - 2, weight: .medium))
                                    .foregroundColor(.white.opacity(0.62))
                                    .padding(.top, 4)
                                    .allowsHitTesting(false)
                            } else {
                                ForEach(Array(engine.subtitles.enumerated()), id: \.element.id) { idx, item in
                                    let isLatest = (idx == engine.subtitles.count - 1) && engine.liveInterimText.isEmpty
                                    VStack(alignment: .leading, spacing: 2) {
                                        if settings.bilingual {
                                            Text(item.original)
                                                .font(.system(size: max(12, settings.fontSize - 4), weight: .regular))
                                                .foregroundColor(.white.opacity(isLatest ? 0.72 : 0.48))
                                        }
                                        Text(item.translated)
                                            .font(.system(size: isLatest ? settings.fontSize : max(13, settings.fontSize - 2), weight: isLatest ? .bold : .regular))
                                            .foregroundColor(.white.opacity(isLatest ? 1.0 : 0.68))
                                    }
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .id(item.id)
                                }

                                if !engine.liveInterimText.isEmpty {
                                    Text(engine.liveInterimText)
                                        .font(.system(size: settings.fontSize, weight: .semibold))
                                        .foregroundColor(.white.opacity(0.88))
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                        .id("interim_bottom")
                                }
                            }
                        }
                        .padding(.vertical, 2)
                    }
                    .onChange(of: engine.subtitles.count) { _ in
                        if let lastId = engine.subtitles.last?.id {
                            withAnimation(.easeOut(duration: 0.15)) {
                                proxy.scrollTo(lastId, anchor: .bottom)
                            }
                        }
                    }
                    .onChange(of: engine.liveInterimText) { _ in
                        proxy.scrollTo("interim_bottom", anchor: .bottom)
                    }
                }

                // 错误提示（若有）
                if let err = engine.errorMessage, !err.isEmpty {
                    Text(err)
                        .font(.system(size: 11, weight: .medium))
                        .foregroundColor(Color(red: 1.0, green: 0.42, blue: 0.42))
                        .lineLimit(2)
                }

                // 底栏：左侧原生拖动区 + 右侧热切内录/麦 + 暂停
                ZStack {
                    NativeWindowDragArea()
                        .frame(height: 24)
                    HStack(spacing: 8) {
                        Text(en ? "Drag header/footer · Resize edges" : "按住顶/底栏拖动 · 四边拉伸缩放")
                            .font(.system(size: 10))
                            .foregroundColor(.white.opacity(0.42))
                            .allowsHitTesting(false)

                        Spacer()

                        Button(action: {
                            Task { await engine.hotSwapAudioSource() }
                        }) {
                            HStack(spacing: 4) {
                                Image(systemName: settings.audioSource == .systemAudio ? "waveform" : "mic")
                                    .font(.system(size: 10, weight: .semibold))
                                Text(settings.audioSource == .systemAudio
                                     ? (en ? "SYS" : "内录")
                                     : (en ? "MIC" : "麦克风"))
                                    .font(.system(size: 10.5, weight: .semibold))
                            }
                            .foregroundColor(Color(white: 0.92))
                            .padding(.horizontal, 9)
                            .padding(.vertical, 3.5)
                            .background(Color.white.opacity(0.14))
                            .overlay(Capsule().stroke(Color.white.opacity(0.14), lineWidth: 0.5))
                            .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)

                        Button(action: { engine.togglePause() }) {
                            Image(systemName: engine.isPaused ? "play.fill" : "pause.fill")
                                .font(.system(size: 11.5, weight: .bold))
                                .foregroundColor(.white)
                                .frame(width: 24, height: 22)
                                .background(Color.white.opacity(0.14))
                                .clipShape(Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
        }
    }
}
