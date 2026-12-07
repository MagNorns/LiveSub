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
            btn.action = #selector(togglePopover(_:))
            btn.target = self
            btn.toolTip = "LiveSub 实时字幕"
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
