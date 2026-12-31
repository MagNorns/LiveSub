import Foundation
import AppKit

struct MacUpdateInfo {
    let latestVersionCode: Int
    let latestVersionName: String
    let downloadUrl: String
    let noteZh: String
    let noteEn: String
}

/// 零服务器远程版本检测管理器（与 Android 共用仓库根目录 remote_config.json）
@MainActor
final class MacUpdateManager: ObservableObject {
    static let shared = MacUpdateManager()

    static let currentVersionCode = 12
    static let currentVersionName = "5.2.0"

    @Published var availableUpdate: MacUpdateInfo? = nil
    @Published var isChecking = false
    @Published var checkMessage: String? = nil

    private let configUrls = [
        "https://cdn.jsdelivr.net/gh/MagNorns/LiveSub@main/remote_config.json",
        "https://fastly.jsdelivr.net/gh/MagNorns/LiveSub@main/remote_config.json",
        "https://raw.githubusercontent.com/MagNorns/LiveSub/main/remote_config.json"
    ]

    private let session: URLSession = {
        let cfg = URLSessionConfiguration.default
        cfg.timeoutIntervalForRequest = 6.0
        cfg.timeoutIntervalForResource = 8.0
        return URLSession(configuration: cfg)
    }()

    func checkForUpdates(manual: Bool = false) {
        guard !isChecking else { return }
        isChecking = true
        if manual { checkMessage = nil }

        Task {
            let fetched = await fetchRemoteUpdate()
            await MainActor.run {
                self.isChecking = false
                if let info = fetched, info.latestVersionCode > Self.currentVersionCode {
                    self.availableUpdate = info
                    if manual {
                        self.checkMessage = AppSettings.shared.isEnglishUi
                            ? "New version v\(info.latestVersionName) available!"
                            : "发现新版本 v\(info.latestVersionName)！"
                    }
                } else {
                    self.availableUpdate = nil
                    if manual {
                        self.checkMessage = AppSettings.shared.isEnglishUi
                            ? "You're up to date (v\(Self.currentVersionName))"
                            : "当前已是最新版 (v\(Self.currentVersionName))"
                    }
                }
            }
        }
    }

    func presentUpdateDialog() {
        guard let info = availableUpdate else {
            openUpdateDownload()
            return
        }
        let en = AppSettings.shared.isEnglishUi
        let note = en ? (info.noteEn.isEmpty ? info.noteZh : info.noteEn) : info.noteZh
        let alert = NSAlert()
        alert.alertStyle = .informational
        alert.messageText = en
            ? "What's New in LiveSub v\(info.latestVersionName)"
            : "发现新版本 LiveSub v\(info.latestVersionName)"
        alert.informativeText = note.isEmpty
            ? (en ? "A newer version of LiveSub for Mac is available." : "LiveSub for Mac 新版本已发布，点击下方按钮立即下载安装。")
            : note
        alert.addButton(withTitle: en ? "Download Update" : "立即下载更新")
        alert.addButton(withTitle: en ? "Later" : "稍后")
        NSApp.activate(ignoringOtherApps: true)
        if alert.runModal() == .alertFirstButtonReturn {
            openUpdateDownload()
        }
    }

    func openUpdateDownload() {
        let target = availableUpdate?.downloadUrl ?? "https://github.com/MagNorns/LiveSub/releases/latest"
        if let url = URL(string: target) {
            NSWorkspace.shared.open(url)
        }
    }

    private func fetchRemoteUpdate() async -> MacUpdateInfo? {
        let ts = Int(Date().timeIntervalSince1970 / 60.0)
        for base in configUrls {
            guard let url = URL(string: "\(base)?t=\(ts)") else { continue }
            var req = URLRequest(url: url)
            req.setValue("LiveSub-Mac/\(Self.currentVersionName)", forHTTPHeaderField: "User-Agent")
            do {
                let (data, resp) = try await session.data(for: req)
                guard (resp as? HTTPURLResponse)?.statusCode == 200,
                      let json = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
                    continue
                }
                let code = json["latest_version_code"] as? Int ?? Self.currentVersionCode
                let name = json["latest_version_name"] as? String ?? Self.currentVersionName
                let macDmg = (json["mac_dmg_url"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                let fallbackUrl = (json["update_url"] as? String ?? "https://github.com/MagNorns/LiveSub/releases/latest")
                    .trimmingCharacters(in: .whitespacesAndNewlines)
                let noteZh = json["update_note_zh"] as? String ?? ""
                let noteEn = json["update_note_en"] as? String ?? ""
                return MacUpdateInfo(
                    latestVersionCode: code,
                    latestVersionName: name,
                    downloadUrl: macDmg.isEmpty ? fallbackUrl : macDmg,
                    noteZh: noteZh,
                    noteEn: noteEn
                )
            } catch {
                continue
            }
        }
        return nil
    }
}
