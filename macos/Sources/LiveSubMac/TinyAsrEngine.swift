import Foundation

/// TinyASR 模型文件管理器（30MB 超轻量离线流式语音引擎，Apache 2.0）
/// 优先国内加速镜像 hf-mirror.com，自动回退官方 huggingface.co，并流式解压 .gz
@MainActor
final class TinyAsrModelManager: ObservableObject {
    static let shared = TinyAsrModelManager()

    @Published var isDownloading = false
    @Published var downloadProgress: Double = 0
    @Published var downloadStatus: String = ""
    @Published var lastError: String? = nil

    private let mirrors = [
        "https://hf-mirror.com/TelegramMessenger/TinyASR/resolve/main/models/",
        "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/"
    ]

    let modelsDir: URL

    init() {
        let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first!
        let dir = appSupport.appendingPathComponent("LiveSub/tinyasr_models", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        self.modelsDir = dir
    }

    func vadFileURL() -> URL {
        modelsDir.appendingPathComponent("silero_vad.onnx")
    }

    func modelFileURL(for lang: SourceSpeechLang) -> URL {
        modelsDir.appendingPathComponent(lang.tinyAsrModelPackName)
    }

    func isReady(for lang: SourceSpeechLang) -> Bool {
        let fm = FileManager.default
        let vad = vadFileURL()
        let asr = modelFileURL(for: lang)
        guard fm.fileExists(atPath: vad.path), fm.fileExists(atPath: asr.path) else { return false }
        let vadSize = (try? fm.attributesOfItem(atPath: vad.path)[.size] as? Int64) ?? 0
        let asrSize = (try? fm.attributesOfItem(atPath: asr.path)[.size] as? Int64) ?? 0
        return vadSize > 100_000 && asrSize > 5_000_000
    }

    func deleteModel(for lang: SourceSpeechLang) {
        try? FileManager.default.removeItem(at: modelFileURL(for: lang))
        objectWillChange.send()
    }

    func downloadModel(for lang: SourceSpeechLang, isEnglishUi: Bool) async -> Bool {
        guard !isDownloading else { return false }
        isDownloading = true
        downloadProgress = 0.02
        lastError = nil
        downloadStatus = isEnglishUi ? "Connecting..." : "正在连接高速镜像..."

        let files: [(remoteGz: String, localURL: URL)] = [
            ("silero_vad.onnx.gz", vadFileURL()),
            ("\(lang.tinyAsrModelPackName).gz", modelFileURL(for: lang))
        ]

        var allOk = true
        for (idx, item) in files.enumerated() {
            let existingSize = (try? FileManager.default.attributesOfItem(atPath: item.localURL.path)[.size] as? Int64) ?? 0
            if existingSize > 100_000 {
                continue
            }

            var downloaded = false
            var lastErrStr = ""
            for mirror in mirrors {
                guard let url = URL(string: mirror + item.remoteGz) else { continue }
                let tmpGz = modelsDir.appendingPathComponent(item.remoteGz + ".tmp")
                try? FileManager.default.removeItem(at: tmpGz)

                do {
                    try await downloadFile(from: url, to: tmpGz) { fraction, mbDone, mbTotal in
                        Task { @MainActor in
                            let base = Double(idx) / Double(files.count)
                            self.downloadProgress = min(0.95, base + fraction / Double(files.count))
                            let sizeText = mbTotal > 0 ? String(format: "%.1f / %.1f MB", mbDone, mbTotal) : String(format: "%.1f MB", mbDone)
                            self.downloadStatus = isEnglishUi
                                ? "Downloading (\(idx + 1)/\(files.count)) \(sizeText)"
                                : "下载中 (\(idx + 1)/\(files.count)) \(sizeText)"
                        }
                    }

                    downloadStatus = isEnglishUi ? "Extracting model..." : "正在解压模型..."
                    let ok = try await gunzipFile(from: tmpGz, to: item.localURL)
                    try? FileManager.default.removeItem(at: tmpGz)
                    if ok {
                        downloaded = true
                        break
                    } else {
                        lastErrStr = "Decompress failed"
                    }
                } catch {
                    try? FileManager.default.removeItem(at: tmpGz)
                    lastErrStr = error.localizedDescription
                }
            }

            if !downloaded {
                lastError = isEnglishUi ? "Download failed: \(lastErrStr)" : "下载失败：\(lastErrStr)"
                allOk = false
                break
            }
        }

        isDownloading = false
        downloadProgress = allOk ? 1.0 : 0
        downloadStatus = allOk ? (isEnglishUi ? "Ready" : "已就绪") : ""
        objectWillChange.send()
        return allOk
    }

    private func downloadFile(
        from url: URL,
        to dest: URL,
        onProgress: @escaping @Sendable (Double, Double, Double) -> Void
    ) async throws {
        try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
            let delegate = FastFileDownloadDelegate(dest: dest, onProgress: onProgress, continuation: cont)
            let cfg = URLSessionConfiguration.default
            cfg.timeoutIntervalForRequest = 60
            cfg.timeoutIntervalForResource = 600
            let session = URLSession(configuration: cfg, delegate: delegate, delegateQueue: nil)
            delegate.session = session
            var req = URLRequest(url: url)
            req.setValue("LiveSub-Mac/5.2", forHTTPHeaderField: "User-Agent")
            session.downloadTask(with: req).resume()
        }
    }

    private func gunzipFile(from gzURL: URL, to destURL: URL) async throws -> Bool {
        try await withCheckedThrowingContinuation { cont in
            DispatchQueue.global(qos: .userInitiated).async {
                let tmpOut = destURL.appendingPathExtension("unpack")
                try? FileManager.default.removeItem(at: tmpOut)
                FileManager.default.createFile(atPath: tmpOut.path, contents: nil)
                guard let outHandle = try? FileHandle(forWritingTo: tmpOut) else {
                    cont.resume(returning: false)
                    return
                }
                let proc = Process()
                proc.executableURL = URL(fileURLWithPath: "/usr/bin/gunzip")
                proc.arguments = ["-c", gzURL.path]
                proc.standardOutput = outHandle
                do {
                    try proc.run()
                    proc.waitUntilExit()
                    try? outHandle.close()
                    if proc.terminationStatus == 0 {
                        try? FileManager.default.removeItem(at: destURL)
                        try FileManager.default.moveItem(at: tmpOut, to: destURL)
                        cont.resume(returning: true)
                    } else {
                        try? FileManager.default.removeItem(at: tmpOut)
                        cont.resume(returning: false)
                    }
                } catch {
                    try? outHandle.close()
                    try? FileManager.default.removeItem(at: tmpOut)
                    cont.resume(throwing: error)
                }
            }
        }
    }
}

/// 线程安全的 TinyASR 原生流式识别封装（直接调用 Rust 编译的 libtinyasr.a C 接口）
final class TinyAsrStreamingSession: @unchecked Sendable {
    private var models: OpaquePointer?
    private var session: OpaquePointer?
    private let langCode: String
    private let lock = NSLock()
    private var pendingCommitText = ""

    init(asrPath: String, vadPath: String, langCode: String) throws {
        self.langCode = langCode
        var errBuf = [CChar](repeating: 0, count: 512)
        guard let m = tinyasr_load_file(asrPath, vadPath, &errBuf, errBuf.count) else {
            let reason = String(cString: errBuf)
            throw NSError(domain: "TinyASR", code: 1, userInfo: [NSLocalizedDescriptionKey: reason.isEmpty ? "tinyasr_load_file failed" : reason])
        }
        tinyasr_set_threads(m, 4)

        var errBuf2 = [CChar](repeating: 0, count: 512)
        guard let s = tinyasr_session_new(m, langCode, nil, 0, 0, &errBuf2, errBuf2.count) else {
            let reason = String(cString: errBuf2)
            tinyasr_free(m)
            throw NSError(domain: "TinyASR", code: 2, userInfo: [NSLocalizedDescriptionKey: reason.isEmpty ? "tinyasr_session_new failed" : reason])
        }
        self.models = m
        self.session = s
    }

    /// 推送 16 kHz 单声道 Float32 PCM，返回 (已定稿新句列表, 当前实时临时字幕)
    func push(pcm16k: [Float]) -> (commits: [String], interim: String?) {
        lock.lock()
        defer { lock.unlock() }
        guard let s = session, !pcm16k.isEmpty else { return ([], nil) }

        let jsonPtr = pcm16k.withUnsafeBufferPointer { buf -> UnsafePointer<CChar>? in
            guard let base = buf.baseAddress else { return nil }
            return tinyasr_session_push(s, base, buf.count)
        }
        guard let ptr = jsonPtr else { return ([], nil) }
        return parseEventsJSON(String(cString: ptr))
    }

    func finish() -> [String] {
        lock.lock()
        defer { lock.unlock() }
        guard let s = session else { return [] }
        guard let ptr = tinyasr_session_finish(s) else { return [] }
        var (commits, _) = parseEventsJSON(String(cString: ptr))
        let rem = pendingCommitText.trimmingCharacters(in: .whitespacesAndNewlines)
        if !rem.isEmpty {
            commits.append(rem)
            pendingCommitText = ""
        }
        return commits
    }

    func close() {
        lock.lock()
        defer { lock.unlock() }
        if let s = session {
            tinyasr_session_free(s)
            session = nil
        }
        if let m = models {
            tinyasr_free(m)
            models = nil
        }
    }

    deinit {
        close()
    }

    private func parseEventsJSON(_ jsonStr: String) -> (commits: [String], interim: String?) {
        guard let data = jsonStr.data(using: .utf8),
              let arr = try? JSONSerialization.jsonObject(with: data) as? [[String: Any]] else {
            return ([], nil)
        }
        let isCJK = (langCode == "zh" || langCode == "ja" || langCode == "ko")
        var commits: [String] = []
        var latestInterim: String? = nil

        for ev in arr {
            guard let type = ev["type"] as? String else { continue }
            if type == "commit", let words = ev["words"] as? [[String: Any]] {
                let text = joinWords(words, isCJK: isCJK)
                if !text.isEmpty {
                    if pendingCommitText.isEmpty {
                        pendingCommitText = text
                    } else {
                        pendingCommitText += (isCJK ? "" : " ") + text
                    }
                    // 若已带句末标点或达到流畅可读长度，立刻定稿提交翻译
                    let endsSentence = pendingCommitText.last.map { ".?!。？！".contains($0) } ?? false
                    let wordCount = pendingCommitText.split(separator: " ").count
                    if endsSentence || pendingCommitText.count >= 52 || wordCount >= 12 {
                        commits.append(pendingCommitText.trimmingCharacters(in: .whitespacesAndNewlines))
                        pendingCommitText = ""
                    }
                }
            } else if type == "partial" {
                let openW = (ev["open"] as? [[String: Any]]) ?? []
                let tailW = (ev["tail"] as? [[String: Any]]) ?? []
                let combined = joinWords(openW + tailW, isCJK: isCJK)
                let preview = [pendingCommitText, combined].filter { !$0.isEmpty }.joined(separator: isCJK ? "" : " ")
                if !preview.isEmpty {
                    latestInterim = preview
                }
            } else if type == "eou" {
                let rem = pendingCommitText.trimmingCharacters(in: .whitespacesAndNewlines)
                if !rem.isEmpty {
                    commits.append(rem)
                    pendingCommitText = ""
                }
            }
        }
        return (commits, latestInterim)
    }

    private func joinWords(_ words: [[String: Any]], isCJK: Bool) -> String {
        var out = ""
        for w in words {
            guard let t = w["text"] as? String, !t.isEmpty else { continue }
            let joinFlag = (w["join"] as? Bool) ?? false
            if out.isEmpty || joinFlag || isCJK {
                out += t
            } else {
                out += " " + t
            }
        }
        return out.trimmingCharacters(in: .whitespacesAndNewlines)
    }
}

/// 原生满速 URLSessionDownloadTask 代理（避免逐字节 async 迭代限速与超时）
private final class FastFileDownloadDelegate: NSObject, URLSessionDownloadDelegate, @unchecked Sendable {
    private let dest: URL
    private let onProgress: @Sendable (Double, Double, Double) -> Void
    private var continuation: CheckedContinuation<Void, Error>?
    private let lock = NSLock()
    private var lastTick: TimeInterval = 0
    var session: URLSession?

    init(
        dest: URL,
        onProgress: @escaping @Sendable (Double, Double, Double) -> Void,
        continuation: CheckedContinuation<Void, Error>
    ) {
        self.dest = dest
        self.onProgress = onProgress
        self.continuation = continuation
    }

    private func finish(_ result: Result<Void, Error>) {
        lock.lock()
        let cont = continuation
        continuation = nil
        let sess = session
        session = nil
        lock.unlock()
        sess?.finishTasksAndInvalidate()
        if let cont {
            switch result {
            case .success: cont.resume(returning: ())
            case .failure(let err): cont.resume(throwing: err)
            }
        }
    }

    func urlSession(
        _ session: URLSession,
        downloadTask: URLSessionDownloadTask,
        didWriteData bytesWritten: Int64,
        totalBytesWritten: Int64,
        totalBytesExpectedToWrite: Int64
    ) {
        let now = Date.timeIntervalSinceReferenceDate
        guard now - lastTick >= 0.12 else { return }
        lastTick = now
        let frac = totalBytesExpectedToWrite > 0
            ? Double(totalBytesWritten) / Double(totalBytesExpectedToWrite)
            : 0.3
        let mbDone = Double(totalBytesWritten) / 1_048_576.0
        let mbTotal = totalBytesExpectedToWrite > 0 ? Double(totalBytesExpectedToWrite) / 1_048_576.0 : -1
        onProgress(frac, mbDone, mbTotal)
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didFinishDownloadingTo location: URL) {
        if let http = downloadTask.response as? HTTPURLResponse, !(200...299).contains(http.statusCode) {
            finish(.failure(NSError(domain: "TinyAsrDownload", code: http.statusCode, userInfo: [NSLocalizedDescriptionKey: "HTTP \(http.statusCode)"])))
            return
        }
        do {
            try? FileManager.default.removeItem(at: dest)
            try FileManager.default.moveItem(at: location, to: dest)
            let size = (try? FileManager.default.attributesOfItem(atPath: dest.path)[.size] as? Int64) ?? 0
            let mb = Double(size) / 1_048_576.0
            onProgress(1.0, mb, mb)
            finish(.success(()))
        } catch {
            finish(.failure(error))
        }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        if let error {
            finish(.failure(error))
        }
    }
}
