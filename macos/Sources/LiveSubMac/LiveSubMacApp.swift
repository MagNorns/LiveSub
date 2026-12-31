import AppKit
import SwiftUI

@main
struct LiveSubMacMain {
    static func main() {
        let app = NSApplication.shared
        let delegate = AppDelegate()
        app.delegate = delegate
        app.setActivationPolicy(.accessory)
        app.run()
    }
}

@MainActor
final class AppDelegate: NSObject, NSApplicationDelegate {
    private var statusItem: NSStatusItem!
    private var popover: NSPopover!

    func applicationDidFinishLaunching(_ notification: Notification) {
        statusItem = NSStatusBar.system.statusItem(withLength: NSStatusItem.variableLength)
        if let btn = statusItem.button {
            btn.image = makeMenuBarIcon()
            btn.image?.isTemplate = true
            btn.action = #selector(handleStatusItemClick(_:))
            btn.target = self
            btn.sendAction(on: [.leftMouseUp, .rightMouseUp])
            btn.toolTip = "LiveSub 实时字幕（左键打开 · 右键快捷菜单）"
        }

        let pop = NSPopover()
        pop.contentSize = NSSize(width: 356, height: 520)
        pop.behavior = .transient
        pop.contentViewController = NSHostingController(rootView: MenuPopoverView())
        self.popover = pop

        // 启动后自动展开一次菜单栏卡片 + 静默检查远程新版本
        MacUpdateManager.shared.checkForUpdates(manual: false)
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.25) { [weak self] in
            self?.showPopover()
        }
    }

    @objc private func handleStatusItemClick(_ sender: AnyObject?) {
        let event = NSApp.currentEvent
        let isRightClick = (event?.type == .rightMouseUp) || (event?.modifierFlags.contains(.control) == true)
        if isRightClick {
            showContextMenu()
        } else {
            togglePopover(sender)
        }
    }

    private func showContextMenu() {
        if popover.isShown {
            popover.performClose(nil)
        }
        let en = AppSettings.shared.isEnglishUi
        let running = LiveCaptureEngine.shared.isRunning
        let menu = NSMenu()

        let toggleTitle = running
            ? (en ? "Stop Live Subtitles" : "停止实时字幕")
            : (en ? "Start Live Subtitles" : "快速启动字幕")
        let toggleItem = NSMenuItem(title: toggleTitle, action: #selector(quickToggleCapture), keyEquivalent: "")
        toggleItem.target = self
        menu.addItem(toggleItem)

        let openItem = NSMenuItem(title: en ? "Open LiveSub" : "打开 LiveSub", action: #selector(openPopoverFromMenu), keyEquivalent: "")
        openItem.target = self
        menu.addItem(openItem)

        menu.addItem(NSMenuItem.separator())

        let quitItem = NSMenuItem(title: en ? "Quit LiveSub" : "退出 LiveSub", action: #selector(quitAppFromMenu), keyEquivalent: "q")
        quitItem.target = self
        menu.addItem(quitItem)

        statusItem.menu = menu
        statusItem.button?.performClick(nil)
        statusItem.menu = nil
    }

    @objc private func quickToggleCapture() {
        let engine = LiveCaptureEngine.shared
        if engine.isRunning {
            engine.stop()
            OverlayPanelController.shared.hide()
        } else {
            OverlayPanelController.shared.show()
            Task { await engine.start() }
        }
    }

    @objc private func openPopoverFromMenu() {
        showPopover()
    }

    @objc private func quitAppFromMenu() {
        LiveCaptureEngine.shared.stop()
        NSApp.terminate(nil)
    }

    @objc private func togglePopover(_ sender: AnyObject?) {
        if popover.isShown {
            popover.performClose(sender)
        } else {
            showPopover()
        }
    }

    private func showPopover() {
        guard let btn = statusItem.button else { return }
        NSApp.activate(ignoringOtherApps: true)
        popover.show(relativeTo: btn.bounds, of: btn, preferredEdge: .minY)
    }

    /// 绘制极简 LiveSub 字幕气泡模板图标（自适应浅色/深色 macOS 菜单栏）
    private func makeMenuBarIcon() -> NSImage {
        let size = NSSize(width: 18, height: 18)
        let img = NSImage(size: size, flipped: false) { rect in
            NSColor.black.setFill()
            let bubble = NSBezierPath(roundedRect: NSRect(x: 1.5, y: 4.5, width: 15, height: 11), xRadius: 3.2, yRadius: 3.2)
            bubble.fill()

            let tail = NSBezierPath()
            tail.move(to: NSPoint(x: 4.5, y: 4.8))
            tail.line(to: NSPoint(x: 7.5, y: 4.8))
            tail.line(to: NSPoint(x: 4.5, y: 2.0))
            tail.close()
            tail.fill()

            // 镂空两条字幕横杠
            NSGraphicsContext.current?.compositingOperation = .clear
            NSBezierPath(roundedRect: NSRect(x: 4.2, y: 11.2, width: 9.6, height: 1.7), xRadius: 0.85, yRadius: 0.85).fill()
            NSBezierPath(roundedRect: NSRect(x: 4.2, y: 7.8, width: 6.0, height: 1.7), xRadius: 0.85, yRadius: 0.85).fill()
            return true
        }
        img.isTemplate = true
        return img
    }
}
