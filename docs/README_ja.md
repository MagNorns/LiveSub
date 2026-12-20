<div align="center">

# LiveSub ❄️

**macOS & Android 対応・完全無料＆オープンソースのリアルタイム翻訳フローティング字幕アプリ**

[![macOS](https://img.shields.io/badge/macOS-13%2B%20Apple%20Silicon%20(762KB)-09090B?style=flat-square)](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub-Mac.dmg)
[![Android](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-09090B?style=flat-square)](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub.apk)
[![Christmas Edition](https://img.shields.io/badge/v5.1.1-Christmas%20Snowfall%20❄️-27272A?style=flat-square)](https://github.com/MagNorns/LiveSub/releases/latest)

[English](../README.md#english) · [简体中文](../README.md#简体中文) · [Tiếng Việt](README_vi.md) · **日本語** · [한국어](README_ko.md) · [Español](README_es.md) · [ダウンロード](https://github.com/MagNorns/LiveSub/releases/latest)

<br/>

<img src="screenshots/livestream-demo.png" alt="LiveSub リアルタイム翻訳フローティング字幕デモ" width="90%" />

</div>

---

## LiveSub とは？

**LiveSub** は、**YouTube、X Spaces、Twitch、Zoom 会議、ポッドキャスト、オンライン講義**の音声をリアルタイムで文字起こし＆翻訳し、画面上にフローティング字幕として表示する**完全無料・オープンソース・超軽量**アプリです。

**100% オープンソース · バックエンドサーバーなし · API キーと翻訳ノートはローカル保存 · 広告ゼロ**

### ダウンロード（ログイン不要）

| プラットフォーム | 直接ダウンロード | 動作環境 |
| :--- | :--- | :--- |
| **macOS** | [**LiveSub-Mac.dmg (762 KB)**](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub-Mac.dmg) | macOS 13+ (Apple Silicon) |
| **Android** | [**LiveSub.apk**](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub.apk) | Android 10+ (API 29+, `arm64-v8a`) |

### 主な特徴（v5.1.1 クリスマス版 ❄️）
- **超軽量ネイティブ macOS 版（わずか `762 KB`）**：Swift + SwiftUI + `ScreenCaptureKit` で開発。**BlackHole などの仮想オーディオドライバは一切不要**。Mac をミュートにしても、イヤホン接続中でもシステム音声を直接キャプチャできます。
- **無料ローカル音声認識 + AI 翻訳**：macOS は Apple Neural Engine、Android は **Sherpa-ONNX**（`SenseVoice Small` / `Whisper`）を搭載。API キー不要で即座に翻訳でき、DeepSeek / ChatGPT / Gemini / Claude によるハイブリッド推敲にも対応。
- **❄️ クリスマス雪降るエフェクト**：設定からいつでもオン・オフ可能な、邪魔にならないミニマルな雪粒子アニメーション。

### macOS 初回起動ガイド
1. `LiveSub-Mac.dmg` を開き、`LiveSub.app` を `Applications` フォルダにドラッグします。
2. 無料オープンソースのため Apple 公証署名がありません。初回起動時にブロックされた場合は、**「システム設定 → プライバシーとセキュリティ → このまま開く」**をクリックするか、ターミナルで以下を実行してください：
   ```bash
   xattr -cr /Applications/LiveSub.app
   ```
3. **「Tap to Start」**を押し、**画面とシステムオーディオの収録**および**音声認識・マイク**の権限を許可すれば完了です。
