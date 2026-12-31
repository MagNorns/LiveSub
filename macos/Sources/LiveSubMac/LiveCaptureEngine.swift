import Foundation
import AVFoundation
import ScreenCaptureKit
import Speech
import CoreMedia
import Combine

/// macOS 原生系统内录（ScreenCaptureKit）+ 麦克风 + Apple 神经引擎实时流式语音识别管理器
@MainActor
final class LiveCaptureEngine: NSObject, ObservableObject {
    static let shared = LiveCaptureEngine()

    @Published var isRunning = false
    @Published var isPaused = false
    @Published var statusText = "已就绪"
    @Published var errorMessage: String? = nil
    @Published var subtitles: [SubtitleEntry] = []
    @Published var liveInterimText: String = ""
    @Published var hasAudioSignal: Bool = false

    private var scStream: SCStream?
    private let audioQueue = DispatchQueue(label: "com.livesub.mac.audio", qos: .userInteractive)
    private var audioEngine: AVAudioEngine?

    private var speechRecognizer: SFSpeechRecognizer?
    private var recognitionRequest: SFSpeechAudioBufferRecognitionRequest?
    private var recognitionTask: SFSpeechRecognitionTask?

    // TinyASR 超轻量离线流式引擎桥接（16kHz Mono Float32）
    private let tinyAsrQueue = DispatchQueue(label: "com.livesub.mac.tinyasr", qos: .userInitiated)
    private nonisolated(unsafe) var tinyAsrSession: TinyAsrStreamingSession?
    private nonisolated(unsafe) var tinyPcmAccum: [Float] = []
    private var activeUsesTinyAsr = false

    // 线程安全桥接：在 audioQueue 内同步拷贝 CMSampleBuffer -> AVAudioPCMBuffer 并直接喂给识别器，避免异步释放失效
    private let reqLock = NSLock()
    private nonisolated(unsafe) var threadSafeRequest: SFSpeechAudioBufferRecognitionRequest?
    private nonisolated(unsafe) var threadSafeActive = false
    private nonisolated(unsafe) var lastSignalUiUpdate: TimeInterval = 0

    private var currentSessionId: UUID?
    private var committedCharCount = 0
    private var latestFullTranscript = ""
    private var consecutiveErrorCount = 0
    private var debounceTask: Task<Void, Never>?
    private var cycleTask: Task<Void, Never>?

    private var settings: AppSettings { AppSettings.shared }
    private var notes: NotesStore { NotesStore.shared }

    private func setThreadSafeState(active: Bool, request: SFSpeechAudioBufferRecognitionRequest?) {
        reqLock.lock()
        threadSafeActive = active
        threadSafeRequest = request
        reqLock.unlock()
    }

    func start() async {
        guard !isRunning else { return }
        errorMessage = nil
        subtitles.removeAll()
        liveInterimText = ""
        isPaused = false
        hasAudioSignal = false
        consecutiveErrorCount = 0

        let en = settings.isEnglishUi
        statusText = en ? "Requesting permissions..." : "正在检查系统权限..."

        // 判断本次是否启用 TinyASR 离线流式引擎（若用户选了 TinyASR 且模型已下载则优先使用；未下载则无缝回退 Apple 内置引擎）
        let useTiny = (settings.asrEngine == .tinyAsr) && TinyAsrModelManager.shared.isReady(for: settings.sourceSpeechLang)
        activeUsesTinyAsr = useTiny

        // 1. 仅当使用 Apple 神经引擎时需要申请系统语音识别权限（TinyASR 纯离线免此权限）
        if !useTiny {
            let speechAuth = await requestSpeechAuthorization()
            guard speechAuth == .authorized else {
                errorMessage = en
                    ? "Please enable Speech Recognition for LiveSub in System Settings → Privacy & Security."
                    : "请在「系统设置 → 隐私与安全性 → 语音识别」中勾选 LiveSub"
                statusText = en ? "Permission needed" : "需要语音识别权限"
                return
            }
        }

        // 2. 启动音频采集（优先 macOS 原生 ScreenCaptureKit 系统内录，插有线/蓝牙耳机或电脑静音均可抓纯数字流！）
        if settings.audioSource == .systemAudio {
            let ok = await startSystemAudioCapture()
            if !ok { return }
        } else {
            let micOk = await requestMicAuthorization()
            guard micOk else {
                errorMessage = en
                    ? "Please enable Microphone permission for LiveSub in System Settings."
                    : "请在「系统设置 → 隐私与安全性 → 麦克风」中勾选 LiveSub"
                statusText = en ? "Mic denied" : "需要麦克风权限"
                return
            }
            if !startMicrophoneCapture() { return }
        }

        // 3. 创建本次双语历史笔记会话
        currentSessionId = notes.createSession(engine: settings.engineDisplayName)
        isRunning = true
        statusText = en ? "Live" : "实时转写"

        // 4. 启动流式端侧语音识别任务
        startRecognitionSession()
        if !activeUsesTinyAsr {
            scheduleRecognitionCycle()
        }
    }

    func stop() {
        isRunning = false
        isPaused = false
        hasAudioSignal = false
        setThreadSafeState(active: false, request: nil)
        debounceTask?.cancel()
        debounceTask = nil
        cycleTask?.cancel()
        cycleTask = nil

        stopRecognitionSession()
        stopAudioCapture()
        notes.pruneEmptySessions()
        currentSessionId = nil
        liveInterimText = ""
        statusText = settings.isEnglishUi ? "Ready" : "已就绪"
    }

    func togglePause() {
        isPaused.toggle()
        setThreadSafeState(active: isRunning && !isPaused, request: recognitionRequest)
        let en = settings.isEnglishUi
        statusText = isPaused ? (en ? "Paused" : "已暂停") : (en ? "Live" : "实时转写")
    }

    func hotSwapAudioSource() async {
        guard isRunning else { return }
        let nextMode: AudioSourceMode = (settings.audioSource == .systemAudio) ? .microphone : .systemAudio
        settings.audioSource = nextMode
        stopAudioCapture()
        stopRecognitionSession()

        if nextMode == .systemAudio {
            let ok = await startSystemAudioCapture()
            if !ok {
                settings.audioSource = .microphone
                _ = startMicrophoneCapture()
            }
        } else {
            let micOk = await requestMicAuthorization()
            if micOk {
                _ = startMicrophoneCapture()
            }
        }
        startRecognitionSession()
    }

    private func requestSpeechAuthorization() async -> SFSpeechRecognizerAuthorizationStatus {
        await withCheckedContinuation { cont in
            SFSpeechRecognizer.requestAuthorization { status in
                cont.resume(returning: status)
            }
        }
    }

    private func requestMicAuthorization() async -> Bool {
        await withCheckedContinuation { cont in
            AVCaptureDevice.requestAccess(for: .audio) { granted in
                cont.resume(returning: granted)
            }
        }
    }

    private func startSystemAudioCapture() async -> Bool {
        let en = settings.isEnglishUi
        do {
            let content = try await SCShareableContent.excludingDesktopWindows(false, onScreenWindowsOnly: false)
            guard let display = content.displays.first else {
                errorMessage = en ? "No display found for system audio capture." : "未找到可用显示器"
                return false
            }

            let filter = SCContentFilter(display: display, excludingWindows: [])
            let config = SCStreamConfiguration()
            config.capturesAudio = true
            config.excludesCurrentProcessAudio = true
            config.sampleRate = 48000
            config.channelCount = 2
            config.width = 16
            config.height = 16
            config.minimumFrameInterval = CMTime(value: 1, timescale: 2)

            let stream = SCStream(filter: filter, configuration: config, delegate: self)
            // 同时注册 .screen 与 .audio 输出，确保 macOS 各版本稳定推送系统混音音频流
            try stream.addStreamOutput(self, type: .screen, sampleHandlerQueue: audioQueue)
            try stream.addStreamOutput(self, type: .audio, sampleHandlerQueue: audioQueue)
            try await stream.startCapture()
            self.scStream = stream
            return true
        } catch {
            errorMessage = en
                ? "Screen & System Audio permission required. Enable LiveSub in System Settings → Privacy & Security → Screen & System Audio Recording, then retry."
                : "需要开启「屏幕录制与系统录音」权限：前往 系统设置 → 隐私与安全性 → 屏幕录制与系统录音 勾选 LiveSub 后重启 App。"
            statusText = en ? "Permission needed" : "需系统录音权限"
            return false
        }
    }

    private func startMicrophoneCapture() -> Bool {
        let engine = AVAudioEngine()
        let inputNode = engine.inputNode
        let format = inputNode.outputFormat(forBus: 0)
        inputNode.removeTap(onBus: 0)
        inputNode.installTap(onBus: 0, bufferSize: 1024, format: format) { [weak self] buffer, _ in
            guard let self else { return }
            self.feedPCMBuffer(buffer)
        }
        do {
            engine.prepare()
            try engine.start()
            self.audioEngine = engine
            return true
        } catch {
            errorMessage = "麦克风启动失败: \(error.localizedDescription)"
            return false
        }
    }

    private func stopAudioCapture() {
        if let stream = scStream {
            Task { try? await stream.stopCapture() }
            scStream = nil
        }
        if let engine = audioEngine {
            engine.inputNode.removeTap(onBus: 0)
            engine.stop()
            audioEngine = nil
        }
    }

    private func startRecognitionSession() {
        stopRecognitionSession()

        if activeUsesTinyAsr {
            let lang = settings.sourceSpeechLang
            let asrPath = TinyAsrModelManager.shared.modelFileURL(for: lang).path
            let vadPath = TinyAsrModelManager.shared.vadFileURL().path
            let langCode = lang.tinyAsrLangCode
            do {
                let s = try TinyAsrStreamingSession(asrPath: asrPath, vadPath: vadPath, langCode: langCode)
                reqLock.lock()
                tinyAsrSession = s
                tinyPcmAccum.removeAll(keepingCapacity: true)
                threadSafeActive = isRunning && !isPaused
                threadSafeRequest = nil
                reqLock.unlock()
                return
            } catch {
                errorMessage = "TinyASR 启动失败，已回退系统引擎: \(error.localizedDescription)"
                activeUsesTinyAsr = false
            }
        }

        let locale = Locale(identifier: settings.sourceSpeechLang.rawValue)
        guard let recognizer = SFSpeechRecognizer(locale: locale), recognizer.isAvailable else {
            errorMessage = settings.isEnglishUi
                ? "Speech recognizer unavailable for \(settings.sourceSpeechLang.rawValue)."
                : "当前语种语音引擎暂不可用，请检查系统语言设置。"
            return
        }
        self.speechRecognizer = recognizer

        let req = SFSpeechAudioBufferRecognitionRequest()
        req.shouldReportPartialResults = true
        // 不强制 requiresOnDeviceRecognition，避免未下载离线听写包的 Mac 静默报错（已装包的 Mac 系统会自动优先端侧执行）
        if #available(macOS 13.0, *) {
            req.addsPunctuation = true
        }
        self.recognitionRequest = req
        self.committedCharCount = 0
        self.latestFullTranscript = ""
        setThreadSafeState(active: isRunning && !isPaused, request: req)

        self.recognitionTask = recognizer.recognitionTask(with: req) { [weak self] result, error in
            guard let self else { return }
            Task { @MainActor in
                guard self.isRunning else { return }

                if let result = result {
                    self.consecutiveErrorCount = 0
                    self.errorMessage = nil
                    let fullText = result.bestTranscription.formattedString
                    self.latestFullTranscript = fullText
                    self.handleStreamingTranscript(fullText, isFinal: result.isFinal)
                }

                if let err = error, self.isRunning {
                    let nsErr = err as NSError
                    let msgLower = err.localizedDescription.lowercased()
                    // Apple 语音引擎在主播停顿/冷场几秒时会抛出正常的 No speech detected / canceled，属于正常静默而非报错，静默续接即可
                    let isBenignSilence = msgLower.contains("no speech")
                        || msgLower.contains("cancel")
                        || [203, 216, 301, 1110].contains(nsErr.code)

                    self.flushPendingTranscript()
                    if isBenignSilence {
                        self.consecutiveErrorCount = 0
                        self.errorMessage = nil
                    } else {
                        self.consecutiveErrorCount += 1
                        if self.consecutiveErrorCount >= 4 {
                            self.errorMessage = "语音识别提示: \(err.localizedDescription)"
                        }
                    }
                    // 短暂间隔后无缝重建识别任务
                    try? await Task.sleep(nanoseconds: 350_000_000)
                    if self.isRunning {
                        self.startRecognitionSession()
                    }
                }
            }
        }
    }

    private func stopRecognitionSession() {
        reqLock.lock()
        threadSafeActive = false
        threadSafeRequest = nil
        let oldTiny = tinyAsrSession
        tinyAsrSession = nil
        tinyPcmAccum.removeAll(keepingCapacity: false)
        reqLock.unlock()

        if let oldTiny {
            tinyAsrQueue.async {
                oldTiny.close()
            }
        }
        recognitionRequest?.endAudio()
        recognitionRequest = nil
        recognitionTask?.cancel()
        recognitionTask = nil
    }

    private func scheduleRecognitionCycle() {
        cycleTask?.cancel()
        cycleTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 45_000_000_000)
                guard let self, self.isRunning else { break }
                self.flushPendingTranscript()
                self.startRecognitionSession()
            }
        }
    }

    private func handleStreamingTranscript(_ fullText: String, isFinal: Bool) {
        if fullText.count < committedCharCount {
            committedCharCount = 0
        }
        let startIdx = fullText.index(fullText.startIndex, offsetBy: min(committedCharCount, fullText.count))
        let delta = String(fullText[startIdx...]).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !delta.isEmpty else { return }

        liveInterimText = delta

        let endsWithPunct = delta.last.map { ".?!。？！".contains($0) } ?? false
        let wordCount = delta.split(separator: " ").count
        if isFinal || (endsWithPunct && delta.count >= 8) || wordCount >= 14 || delta.count >= 58 {
            commitDelta(delta, newCommittedLength: fullText.count)
            return
        }

        debounceTask?.cancel()
        debounceTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 1_000_000_000)
            guard !Task.isCancelled, let self, self.isRunning else { return }
            self.flushPendingTranscript()
        }
    }

    private func flushPendingTranscript() {
        let fullText = latestFullTranscript
        guard fullText.count > committedCharCount else { return }
        let startIdx = fullText.index(fullText.startIndex, offsetBy: committedCharCount)
        let delta = String(fullText[startIdx...]).trimmingCharacters(in: .whitespacesAndNewlines)
        if !delta.isEmpty {
            commitDelta(delta, newCommittedLength: fullText.count)
        }
    }

    private func commitDelta(_ original: String, newCommittedLength: Int) {
        debounceTask?.cancel()
        committedCharCount = newCommittedLength
        liveInterimText = ""

        let srcLang = settings.sourceSpeechLang.rawValue
        let tgtLang = settings.targetLang.rawValue
        let hybrid = settings.hybridCloudPolish
        let prov = settings.cloudProvider
        let key = settings.apiKey
        let url = settings.baseUrl
        let model = settings.modelName
        let sessionId = currentSessionId

        Task {
            let translated = await TranslationService.shared.translate(
                text: original,
                sourceLang: srcLang,
                targetLang: tgtLang,
                hybridCloud: hybrid,
                provider: prov,
                apiKey: key,
                baseUrl: url,
                modelName: model
            )
            await MainActor.run {
                let finalTrans = translated.isEmpty ? original : translated
                let entry = SubtitleEntry(original: original, translated: finalTrans)
                self.subtitles.append(entry)
                if self.subtitles.count > 120 {
                    self.subtitles.removeFirst()
                }
                if let sid = sessionId {
                    self.notes.appendEntry(sessionId: sid, original: original, translated: finalTrans)
                }
            }
        }
    }

    // MARK: - 同步音频喂送（在 audioQueue 上执行，零异步缓冲失效风险）

    private nonisolated func feedPCMBuffer(_ buffer: AVAudioPCMBuffer) {
        reqLock.lock()
        let active = threadSafeActive
        let req = threadSafeRequest
        let tiny = tinyAsrSession
        reqLock.unlock()

        guard active else { return }

        if let req {
            req.append(buffer)
        } else if let tiny {
            let samples16k = downsampleTo16kMono(buffer)
            if !samples16k.isEmpty {
                tinyAsrQueue.async { [weak self] in
                    guard let self else { return }
                    self.tinyPcmAccum.append(contentsOf: samples16k)
                    // 每累计 ~200ms (3200 samples) 推一次流式引擎，低延迟高吞吐
                    guard self.tinyPcmAccum.count >= 3200 else { return }
                    let chunk = self.tinyPcmAccum
                    self.tinyPcmAccum.removeAll(keepingCapacity: true)
                    let (commits, interim) = tiny.push(pcm16k: chunk)
                    if !commits.isEmpty || interim != nil {
                        Task { @MainActor in
                            guard self.isRunning else { return }
                            if let interim, !interim.isEmpty {
                                self.liveInterimText = interim
                            }
                            for line in commits {
                                self.commitDelta(line, newCommittedLength: 0)
                            }
                        }
                    }
                }
            }
        } else {
            return
        }

        // 轻量检测是否有音频能量，每 0.6 秒刷新一次信号指示
        let now = Date().timeIntervalSinceReferenceDate
        if now - lastSignalUiUpdate > 0.6 {
            lastSignalUiUpdate = now
            let activeWave = hasEnergy(in: buffer)
            Task { @MainActor in
                if self.isRunning && !self.isPaused && self.hasAudioSignal != activeWave {
                    self.hasAudioSignal = activeWave
                }
            }
        }
    }

    /// 将任意采样率/声道的 Float32 AVAudioPCMBuffer 快速降采样混音为 16kHz Mono Float32（供 TinyASR 使用）
    private nonisolated func downsampleTo16kMono(_ buffer: AVAudioPCMBuffer) -> [Float] {
        let frames = Int(buffer.frameLength)
        guard frames > 0, let channelData = buffer.floatChannelData else { return [] }
        let srcRate = buffer.format.sampleRate
        let channels = Int(buffer.format.channelCount)
        guard srcRate > 0, channels > 0 else { return [] }

        let ratio = srcRate / 16000.0
        let outCount = max(1, Int(Double(frames) / ratio))
        var out = [Float](repeating: 0, count: outCount)
        let ch0 = channelData[0]
        let ch1 = channels > 1 ? channelData[1] : nil

        for i in 0..<outCount {
            let srcIdx = min(frames - 1, Int(Double(i) * ratio))
            if let ch1 {
                out[i] = (ch0[srcIdx] + ch1[srcIdx]) * 0.5
            } else {
                out[i] = ch0[srcIdx]
            }
        }
        return out
    }

    private nonisolated func hasEnergy(in buffer: AVAudioPCMBuffer) -> Bool {
        let frames = Int(buffer.frameLength)
        guard frames > 0, let ptr = buffer.floatChannelData else { return false }
        let samples = ptr[0]
        var peak: Float = 0
        let step = max(1, frames / 128)
        var i = 0
        while i < frames {
            let v = abs(samples[i])
            if v > peak { peak = v }
            i += step
        }
        return peak > 0.002
    }

    private nonisolated func makePCMBuffer(from sampleBuffer: CMSampleBuffer) -> AVAudioPCMBuffer? {
        guard let formatDesc = CMSampleBufferGetFormatDescription(sampleBuffer),
              let asbdPtr = CMAudioFormatDescriptionGetStreamBasicDescription(formatDesc) else {
            return nil
        }
        var asbd = asbdPtr.pointee
        guard let format = AVAudioFormat(streamDescription: &asbd) else { return nil }
        let frameCount = AVAudioFrameCount(CMSampleBufferGetNumSamples(sampleBuffer))
        guard frameCount > 0,
              let pcmBuffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: frameCount) else {
            return nil
        }
        pcmBuffer.frameLength = frameCount
        let status = CMSampleBufferCopyPCMDataIntoAudioBufferList(
            sampleBuffer,
            at: 0,
            frameCount: Int32(frameCount),
            into: pcmBuffer.mutableAudioBufferList
        )
        return status == noErr ? pcmBuffer : nil
    }
}

extension LiveCaptureEngine: SCStreamOutput, SCStreamDelegate {
    nonisolated func stream(_ stream: SCStream, didOutputSampleBuffer sampleBuffer: CMSampleBuffer, of type: SCStreamOutputType) {
        guard type == .audio, sampleBuffer.isValid else { return }
        if let pcm = makePCMBuffer(from: sampleBuffer) {
            feedPCMBuffer(pcm)
        }
    }

    nonisolated func stream(_ stream: SCStream, didStopWithError error: Error) {
        Task { @MainActor in
            if self.isRunning {
                self.errorMessage = "内录流已中断: \(error.localizedDescription)"
            }
        }
    }
}
