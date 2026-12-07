import Foundation

/// 零门槛免费极速翻译 + 云端大模型混合润色服务（与 Android 端共用同一套多路兜底策略）
actor TranslationService {
    static let shared = TranslationService()

    private let session: URLSession = {
        let cfg = URLSessionConfiguration.default
        cfg.timeoutIntervalForRequest = 4.0
        cfg.timeoutIntervalForResource = 6.0
        return URLSession(configuration: cfg)
    }()

    func translate(
        text: String,
        sourceLang: String,
        targetLang: String,
        hybridCloud: Bool,
        provider: CloudProvider,
        apiKey: String,
        baseUrl: String,
        modelName: String
    ) async -> String {
        let cleaned = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty else { return "" }

        // 源语种与目标语种一致时直接返回原文
        let srcShort = sourceLang.split(separator: "-").first.map(String.init)?.lowercased() ?? "en"
        let tgtShort = targetLang.split(separator: "-").first.map(String.init)?.lowercased() ?? "zh"
        if srcShort == tgtShort {
            return cleaned
        }

        // 1. 混合润色模式（用户填写了云端 API Key）
        let trimmedKey = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        if hybridCloud && !trimmedKey.isEmpty {
            if let polished = await translateViaCloudLLM(
                text: cleaned,
                targetLang: targetLang,
                provider: provider,
                apiKey: trimmedKey,
                baseUrl: baseUrl,
                modelName: modelName
            ), !polished.isEmpty {
                return polished
            }
        }

        // 2. 路线 A: Google GTX 免 Key 极速翻译（~150ms）
        if let gtx = await translateViaGTX(text: cleaned, targetLang: targetLang), !gtx.isEmpty {
            return gtx
        }

        // 3. 路线 B: 国内无代理直连有道轻接口（中文目标或中英互译）
        if targetLang.lowercased().hasPrefix("zh") || (srcShort == "zh" && tgtShort == "en") {
            if let yd = await translateViaYoudao(text: cleaned), !yd.isEmpty {
                return yd
            }
        }

        // 4. 路线 C: MyMemory 全球公共免 Key 接口兜底
        if let mm = await translateViaMyMemory(text: cleaned, sourceLang: srcShort, targetLang: targetLang), !mm.isEmpty {
            return mm
        }

        return cleaned
    }

    private func translateViaGTX(text: String, targetLang: String) async -> String? {
        guard let encoded = text.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed),
              let url = URL(string: "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=\(targetLang)&dt=t&q=\(encoded)") else {
            return nil
        }
        var req = URLRequest(url: url)
        req.setValue("Mozilla/5.0", forHTTPHeaderField: "User-Agent")
        do {
            let (data, resp) = try await session.data(for: req)
            guard (resp as? HTTPURLResponse)?.statusCode == 200,
                  let root = try JSONSerialization.jsonObject(with: data) as? [Any],
                  let sentences = root.first as? [Any] else {
                return nil
            }
            var out = ""
            for item in sentences {
                if let pair = item as? [Any], let seg = pair.first as? String {
                    out += seg
                }
            }
            return out.trimmingCharacters(in: .whitespacesAndNewlines)
        } catch {
            return nil
        }
    }

    private func translateViaYoudao(text: String) async -> String? {
        guard let encoded = text.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed),
              let url = URL(string: "https://fanyi.youdao.com/translate?&doctype=json&type=AUTO&i=\(encoded)") else {
            return nil
        }
        var req = URLRequest(url: url)
        req.setValue("Mozilla/5.0", forHTTPHeaderField: "User-Agent")
        do {
            let (data, resp) = try await session.data(for: req)
            guard (resp as? HTTPURLResponse)?.statusCode == 200,
                  let root = try JSONSerialization.jsonObject(with: data) as? [String: Any],
                  (root["errorCode"] as? Int) == 0,
                  let outer = root["translateResult"] as? [[[String: Any]]] else {
                return nil
            }
            var out = ""
            for group in outer {
                for seg in group {
                    if let tgt = seg["tgt"] as? String {
                        out += tgt
                    }
                }
            }
            return out.trimmingCharacters(in: .whitespacesAndNewlines)
        } catch {
            return nil
        }
    }

    private func translateViaMyMemory(text: String, sourceLang: String, targetLang: String) async -> String? {
        guard let encoded = text.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed),
              let pair = "\(sourceLang)|\(targetLang)".addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed),
              let url = URL(string: "https://api.mymemory.translated.net/get?q=\(encoded)&langpair=\(pair)") else {
            return nil
        }
        do {
            let (data, resp) = try await session.data(from: url)
            guard (resp as? HTTPURLResponse)?.statusCode == 200,
                  let root = try JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let respData = root["responseData"] as? [String: Any],
                  let translated = respData["translatedText"] as? String,
                  !translated.uppercased().contains("MYMEMORY WARNING") else {
                return nil
            }
            return translated.trimmingCharacters(in: .whitespacesAndNewlines)
        } catch {
            return nil
        }
    }

    private func translateViaCloudLLM(
        text: String,
        targetLang: String,
        provider: CloudProvider,
        apiKey: String,
        baseUrl: String,
        modelName: String
    ) async -> String? {
        let sysPrompt = "You are a real-time live subtitle translator. Translate the spoken sentence directly into natural, concise \(targetLang). Output ONLY the translation without quotes or explanations."
        let cleanBase = baseUrl.trimmingCharacters(in: .whitespacesAndNewlines).trimmingCharacters(in: CharacterSet(charactersIn: "/"))

        if provider == .claude {
            guard let url = URL(string: "\(cleanBase)/v1/messages") else { return nil }
            var req = URLRequest(url: url)
            req.httpMethod = "POST"
            req.setValue(apiKey, forHTTPHeaderField: "x-api-key")
            req.setValue("2023-06-01", forHTTPHeaderField: "anthropic-version")
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            let body: [String: Any] = [
                "model": modelName.isEmpty ? provider.defaultModel : modelName,
                "max_tokens": 256,
                "system": sysPrompt,
                "messages": [["role": "user", "content": text]]
            ]
            req.httpBody = try? JSONSerialization.data(withJSONObject: body)
            do {
                let (data, resp) = try await session.data(for: req)
                guard (resp as? HTTPURLResponse)?.statusCode == 200,
                      let root = try JSONSerialization.jsonObject(with: data) as? [String: Any],
                      let content = root["content"] as? [[String: Any]],
                      let first = content.first?["text"] as? String else {
                    return nil
                }
                return first.trimmingCharacters(in: .whitespacesAndNewlines)
            } catch {
                return nil
            }
        } else {
            let endpoint = cleanBase.hasSuffix("/chat/completions") ? cleanBase : "\(cleanBase)/chat/completions"
            guard let url = URL(string: endpoint) else { return nil }
            var req = URLRequest(url: url)
            req.httpMethod = "POST"
            req.setValue("Bearer \(apiKey)", forHTTPHeaderField: "Authorization")
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            let body: [String: Any] = [
                "model": modelName.isEmpty ? provider.defaultModel : modelName,
                "temperature": 0.2,
                "messages": [
                    ["role": "system", "content": sysPrompt],
                    ["role": "user", "content": text]
                ]
            ]
            req.httpBody = try? JSONSerialization.data(withJSONObject: body)
            do {
                let (data, resp) = try await session.data(for: req)
                guard (resp as? HTTPURLResponse)?.statusCode == 200,
                      let root = try JSONSerialization.jsonObject(with: data) as? [String: Any],
                      let choices = root["choices"] as? [[String: Any]],
                      let msg = choices.first?["message"] as? [String: Any],
                      let content = msg["content"] as? String else {
                    return nil
                }
                return content.trimmingCharacters(in: .whitespacesAndNewlines)
            } catch {
                return nil
            }
        }
    }
}
