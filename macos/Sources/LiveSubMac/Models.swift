import Foundation
import SwiftUI

enum AudioSourceMode: String, CaseIterable, Codable {
    case systemAudio
    case microphone

    func label(_ en: Bool) -> String {
        switch self {
        case .systemAudio: return en ? "System Audio (Zero Noise)" : "系统内录（不录环境杂音）"
        case .microphone: return en ? "Microphone" : "麦克风收音"
        }
    }
}

enum MacAsrEngine: String, CaseIterable, Codable {
    case tinyAsr
    case appleNeural

    func label(_ en: Bool) -> String {
        switch self {
        case .tinyAsr: return en ? "TinyASR (~30 MB)" : "TinyASR（~30MB 离线）"
        case .appleNeural: return en ? "Apple Neural (Built-in)" : "Apple 神经引擎（内置）"
        }
    }
}

enum SourceSpeechLang: String, CaseIterable, Identifiable, Codable {
    case enUS = "en-US"
    case jaJP = "ja-JP"
    case koKR = "ko-KR"
    case zhCN = "zh-CN"
    case frFR = "fr-FR"
    case deDE = "de-DE"
    case esES = "es-ES"

    var id: String { rawValue }

    var tinyAsrLangCode: String {
        switch self {
        case .enUS: return "en"
        case .jaJP: return "ja"
        case .koKR: return "ko"
        case .zhCN: return "zh"
        case .frFR: return "fr"
        case .deDE: return "de"
        case .esES: return "es"
        }
    }

    var tinyAsrModelPackName: String {
        switch self {
        case .enUS, .esES: return "en-es-it-pt.tzf"
        case .jaJP: return "ja.tzf"
        case .koKR: return "ko.tzf"
        case .zhCN: return "zh.tzf"
        case .frFR, .deDE: return "fr-de.tzf"
        }
    }

    var tinyAsrSizeLabel: String {
        switch self {
        case .enUS, .esES: return "~31 MB"
        case .frFR, .deDE: return "~31 MB"
        case .zhCN: return "~36 MB"
        case .koKR: return "~36 MB"
        case .jaJP: return "~37 MB"
        }
    }

    func label(_ en: Bool) -> String {
        switch self {
        case .enUS: return en ? "English" : "英语 (English)"
        case .jaJP: return en ? "Japanese" : "日语 (日本語)"
        case .koKR: return en ? "Korean" : "韩语 (한국어)"
        case .zhCN: return en ? "Chinese" : "中文"
        case .frFR: return en ? "French" : "法语"
        case .deDE: return en ? "German" : "德语"
        case .esES: return en ? "Spanish" : "西班牙语"
        }
    }
}

enum TargetLang: String, CaseIterable, Identifiable, Codable {
    case zhCN = "zh-CN"
    case en = "en"
    case ja = "ja"
    case ko = "ko"
    case vi = "vi"
    case zhTW = "zh-TW"
    case fr = "fr"
    case de = "de"
    case es = "es"

    var id: String { rawValue }

    func label(_ enUi: Bool) -> String {
        switch self {
        case .zhCN: return enUi ? "Chinese (Simplified)" : "简体中文"
        case .zhTW: return enUi ? "Chinese (Traditional)" : "繁体中文"
        case .en: return enUi ? "English" : "英语 (English)"
        case .ja: return enUi ? "Japanese" : "日语 (日本語)"
        case .ko: return enUi ? "Korean" : "韩语 (한국어)"
        case .vi: return enUi ? "Vietnamese" : "越南语 (Tiếng Việt)"
        case .fr: return enUi ? "French" : "法语"
        case .de: return enUi ? "German" : "德语"
        case .es: return enUi ? "Spanish" : "西班牙语"
        }
    }
}

enum CloudProvider: String, CaseIterable, Identifiable, Codable {
    case deepseek
    case openai
    case gemini
    case claude
    case custom

    var id: String { rawValue }

    var displayName: String {
        switch self {
        case .deepseek: return "DeepSeek"
        case .openai: return "ChatGPT"
        case .gemini: return "Gemini"
        case .claude: return "Claude"
        case .custom: return "Custom"
        }
    }

    var defaultBaseUrl: String {
        switch self {
        case .deepseek: return "https://api.deepseek.com"
        case .openai: return "https://api.openai.com/v1"
        case .gemini: return "https://generativelanguage.googleapis.com/v1beta/openai"
        case .claude: return "https://api.anthropic.com"
        case .custom: return "https://api.openai.com/v1"
        }
    }

    var defaultModel: String {
        switch self {
        case .deepseek: return "deepseek-chat"
        case .openai: return "gpt-4o-mini"
        case .gemini: return "gemini-2.0-flash"
        case .claude: return "claude-3-5-haiku-latest"
        case .custom: return "gpt-4o-mini"
        }
    }
}

struct SubtitleEntry: Identifiable, Codable, Equatable {
    let id: UUID
    let timestamp: Date
    let original: String
    let translated: String

    init(id: UUID = UUID(), timestamp: Date = Date(), original: String, translated: String) {
        self.id = id
        self.timestamp = timestamp
        self.original = original
        self.translated = translated
    }
}

struct NoteSession: Identifiable, Codable, Equatable {
    let id: UUID
    let title: String
    let engine: String
    let createdAt: Date
    var entries: [SubtitleEntry]
}

@MainActor
final class AppSettings: ObservableObject {
    static let shared = AppSettings()

    @Published var isEnglishUi: Bool {
        didSet { UserDefaults.standard.set(isEnglishUi, forKey: "mac_en_ui") }
    }
    @Published var audioSource: AudioSourceMode {
        didSet { UserDefaults.standard.set(audioSource.rawValue, forKey: "mac_audio_source") }
    }
    @Published var sourceSpeechLang: SourceSpeechLang {
        didSet { UserDefaults.standard.set(sourceSpeechLang.rawValue, forKey: "mac_src_lang") }
    }
    @Published var targetLang: TargetLang {
        didSet { UserDefaults.standard.set(targetLang.rawValue, forKey: "mac_tgt_lang") }
    }
    @Published var bilingual: Bool {
        didSet { UserDefaults.standard.set(bilingual, forKey: "mac_bilingual") }
    }
    @Published var fontSize: Double {
        didSet { UserDefaults.standard.set(fontSize, forKey: "mac_font_size") }
    }
    @Published var opacityPercent: Double {
        didSet { UserDefaults.standard.set(opacityPercent, forKey: "mac_opacity") }
    }
    @Published var asrEngine: MacAsrEngine {
        didSet { UserDefaults.standard.set(asrEngine.rawValue, forKey: "mac_asr_engine") }
    }
    @Published var christmasSnowEnabled: Bool {
        didSet { UserDefaults.standard.set(christmasSnowEnabled, forKey: "mac_xmas_snow") }
    }
    @Published var hybridCloudPolish: Bool {
        didSet { UserDefaults.standard.set(hybridCloudPolish, forKey: "mac_hybrid_polish") }
    }
    @Published var cloudProvider: CloudProvider {
        didSet { UserDefaults.standard.set(cloudProvider.rawValue, forKey: "mac_cloud_provider") }
    }
    @Published var apiKey: String {
        didSet { UserDefaults.standard.set(apiKey, forKey: "mac_api_key_\(cloudProvider.rawValue)") }
    }
    @Published var baseUrl: String {
        didSet { UserDefaults.standard.set(baseUrl, forKey: "mac_base_url_\(cloudProvider.rawValue)") }
    }
    @Published var modelName: String {
        didSet { UserDefaults.standard.set(modelName, forKey: "mac_model_\(cloudProvider.rawValue)") }
    }

    init() {
        let d = UserDefaults.standard
        self.isEnglishUi = d.bool(forKey: "mac_en_ui")
        self.audioSource = AudioSourceMode(rawValue: d.string(forKey: "mac_audio_source") ?? "") ?? .systemAudio
        self.sourceSpeechLang = SourceSpeechLang(rawValue: d.string(forKey: "mac_src_lang") ?? "") ?? .enUS
        self.targetLang = TargetLang(rawValue: d.string(forKey: "mac_tgt_lang") ?? "") ?? .zhCN
        self.bilingual = d.object(forKey: "mac_bilingual") == nil ? false : d.bool(forKey: "mac_bilingual")
        self.fontSize = d.object(forKey: "mac_font_size") == nil ? 18.0 : d.double(forKey: "mac_font_size")
        self.opacityPercent = d.object(forKey: "mac_opacity") == nil ? 80.0 : d.double(forKey: "mac_opacity")
        self.asrEngine = MacAsrEngine(rawValue: d.string(forKey: "mac_asr_engine") ?? "") ?? .appleNeural
        self.christmasSnowEnabled = d.object(forKey: "mac_xmas_snow") == nil ? false : d.bool(forKey: "mac_xmas_snow")
        self.hybridCloudPolish = d.bool(forKey: "mac_hybrid_polish")
        let prov = CloudProvider(rawValue: d.string(forKey: "mac_cloud_provider") ?? "") ?? .deepseek
        self.cloudProvider = prov
        self.apiKey = d.string(forKey: "mac_api_key_\(prov.rawValue)") ?? ""
        self.baseUrl = d.string(forKey: "mac_base_url_\(prov.rawValue)") ?? prov.defaultBaseUrl
        self.modelName = d.string(forKey: "mac_model_\(prov.rawValue)") ?? prov.defaultModel
    }

    func switchCloudProvider(_ provider: CloudProvider) {
        let d = UserDefaults.standard
        cloudProvider = provider
        apiKey = d.string(forKey: "mac_api_key_\(provider.rawValue)") ?? ""
        baseUrl = d.string(forKey: "mac_base_url_\(provider.rawValue)") ?? provider.defaultBaseUrl
        modelName = d.string(forKey: "mac_model_\(provider.rawValue)") ?? provider.defaultModel
    }

    var engineDisplayName: String {
        let base: String
        switch asrEngine {
        case .tinyAsr:
            base = isEnglishUi ? "TinyASR Offline" : "TinyASR 离线"
        case .appleNeural:
            base = isEnglishUi ? "Apple Neural ASR" : "本地神经引擎"
        }
        if hybridCloudPolish && !apiKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return "\(base) + \(cloudProvider.displayName)"
        }
        return base
    }
}

@MainActor
final class NotesStore: ObservableObject {
    static let shared = NotesStore()

    @Published var sessions: [NoteSession] = []
    private let fileURL: URL

    init() {
        let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first!
        let dir = appSupport.appendingPathComponent("LiveSub", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        self.fileURL = dir.appendingPathComponent("notes.json")
        load()
    }

    func createSession(engine: String) -> UUID {
        let fmt = DateFormatter()
        fmt.dateFormat = "MM-dd HH:mm"
        let title = "\(fmt.string(from: Date())) 直播笔记"
        let session = NoteSession(id: UUID(), title: title, engine: engine, createdAt: Date(), entries: [])
        sessions.insert(session, at: 0)
        save()
        return session.id
    }

    func appendEntry(sessionId: UUID, original: String, translated: String) {
        guard let idx = sessions.firstIndex(where: { $0.id == sessionId }) else { return }
        sessions[idx].entries.append(SubtitleEntry(original: original, translated: translated))
        save()
    }

    func pruneEmptySessions() {
        sessions.removeAll { $0.entries.isEmpty }
        save()
    }

    func deleteSession(_ id: UUID) {
        sessions.removeAll { $0.id == id }
        save()
    }

    func exportText(for session: NoteSession) -> String {
        let fmt = DateFormatter()
        fmt.dateFormat = "HH:mm:ss"
        return session.entries.map { entry in
            "[\(fmt.string(from: entry.timestamp))]\n\(entry.translated)\n\(entry.original)"
        }.joined(separator: "\n\n")
    }

    private func load() {
        guard let data = try? Data(contentsOf: fileURL),
              let decoded = try? JSONDecoder().decode([NoteSession].self, from: data) else {
            return
        }
        sessions = decoded
    }

    private func save() {
        if let data = try? JSONEncoder().encode(sessions) {
            try? data.write(to: fileURL, options: .atomic)
        }
    }
}
