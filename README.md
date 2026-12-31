<div align="center">

# LiveSub ❄️

**Free, Open-Source Live Captions & Real-Time Floating Subtitle Translator for macOS & Android**  
**Open-source alternative to Google Live Caption & Live Translate (System Audio, No Root, No Virtual Audio Driver)**  
**免费离线开源实时悬浮字幕 · 内录同声传译 · 生肉视频/外语直播翻译（macOS 762 KB & Android 免 Root）**

[![macOS](https://img.shields.io/badge/macOS-13%2B%20Apple%20Silicon%20(1.2MB)-09090B?style=flat-square)](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub-Mac.dmg)
[![Android](https://img.shields.io/badge/Android-10%2B%20(No%20Root)-09090B?style=flat-square)](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub.apk)
[![License: MIT](https://img.shields.io/badge/License-MIT-10B981?style=flat-square)](LICENSE)
[![Release](https://img.shields.io/badge/Release-v5.2.0%20TinyASR-27272A?style=flat-square)](https://github.com/MagNorns/LiveSub/releases/latest)

[English](#english) · [简体中文](#简体中文) · [Tiếng Việt](docs/README_vi.md) · [日本語](docs/README_ja.md) · [한국어](docs/README_ko.md) · [Español](docs/README_es.md) · [Direct Download](https://github.com/MagNorns/LiveSub/releases/latest) · [𝕏 @MagNornsX](https://x.com/MagNornsX)

<br/>

### 💻 macOS Showcase (App UI · Authorization · Live Usage)

<table>
  <tr>
    <td align="center" width="28%">
      <img src="docs/screenshots/macos-popover.jpg" alt="LiveSub for macOS — Menu Bar App UI with Christmas snowfall" width="190" /><br/>
      <sub><b>1. App UI（软件界面）</b><br/>Menu Bar Popover · 762 KB</sub>
    </td>
    <td align="center" width="27%">
      <img src="docs/screenshots/mac-4-screen-audio-perm.jpg" alt="LiveSub for macOS — Native ScreenCaptureKit system audio permission prompt" width="190" /><br/>
      <sub><b>2. Authorization（授权界面）</b><br/>1-Click System Audio Permission</sub>
    </td>
    <td align="center" width="45%">
      <img src="docs/screenshots/livestream-demo.png" alt="LiveSub for macOS — Live bilingual floating subtitles over YouTube livestream" width="100%" /><br/>
      <sub><b>3. Live Usage（使用界面）</b><br/>Floating bilingual subtitles over YouTube / X Spaces</sub>
    </td>
  </tr>
</table>

<p align="center">
  <img src="docs/screenshots/mac-6-overlay-en.png" alt="LiveSub for macOS — English floating subtitle bar with Apple Neural ASR and Christmas snowfall" width="76%" /><br/>
  <sub><b>macOS Floating Bar (EN)</b> · Apple Neural ASR · Christmas Snowfall · 1-tap <code>SYS ⇄ MIC</code> · <a href="#macos-first-launch-guide">📸 6-Step Install & Permission Guide（查看 6 步安装授权图文）</a></sub>
</p>

### 📱 Android Showcase (App UI · Live Overlay)

<table>
  <tr>
    <td align="center" width="42%">
      <img src="docs/screenshots/android-christmas.png" alt="LiveSub for Android — Home UI and floating bilingual subtitle overlay" width="230" /><br/>
      <sub><b>1. App UI & Floating Overlay（软件与悬浮窗界面）</b><br/>Minimalist single-button home + Christmas snowfall overlay</sub>
    </td>
    <td align="center" width="58%">
      <img src="docs/screenshots/macos-overlay.png" alt="LiveSub — Frosted glass floating subtitle bar with SYS/MIC toggle" width="100%" /><br/>
      <sub><b>2. Subtitle Bar Detail（悬浮字幕细节）</b><br/>Drag edges to resize · 1-tap <code>SYS ⇄ MIC</code> hot-swap</sub>
    </td>
  </tr>
</table>

</div>

---

## English

**LiveSub (`MagNorns/LiveSub`)** is a free, open-source, ultra-lightweight **Live Captions & Live Translate floating subtitle app** for **macOS (762 KB, Apple Silicon) and Android 10+ (No Root)** — built for **YouTube, X Spaces, Twitch, Anime / VTuber / Raw Videos, Podcasts, Zoom meetings, and online lectures**.

Unlike microphone-only caption tools, LiveSub captures **internal system audio directly** (zero virtual audio driver / no BlackHole on macOS; No Root `AudioPlaybackCapture` on Android) and combines **offline Whisper + SenseVoice (Sherpa-ONNX) / Apple Neural Engine** with optional **BYOK AI Hybrid Polish (DeepSeek / ChatGPT / Gemini / Claude)** and **local bilingual notes export**.

**100% Open Source (MIT) · Zero Backend Server · API Keys & Bilingual Notes Stored Locally · Zero Ads**

### Why LiveSub? (Quick Comparison)

| Feature | **LiveSub (`MagNorns/LiveSub`)** | Google Live Caption | Mic-Only Offline Tools |
| :--- | :---: | :---: | :---: |
| **Platforms** | **macOS (762 KB) + Android 10+** | Pixel / select Android | Android only |
| **Internal System Audio** | ✅ Works muted & with headphones | ✅ | ❌ Speaker bleed / mic only |
| **No Root / No Virtual Driver** | ✅ No Root · No BlackHole | ✅ | ✅ |
| **Free Offline ASR** | ✅ **TinyASR (30MB)** + Apple Neural + Whisper + SenseVoice | ✅ | ✅ |
| **BYOK AI Hybrid Polish** | ✅ DeepSeek / GPT / Gemini / Claude | ❌ | ❌ |
| **Bilingual Notes Export** | ✅ Local session history | ❌ | ❌ |
| **Open Source (MIT)** | ✅ 100% Free & Open Source | ❌ Proprietary | Varies |

### Direct Download (No Login Required)

| Platform | Direct Download | Requirements |
| :--- | :--- | :--- |
| **macOS** | [**LiveSub-Mac.dmg (762 KB)**](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub-Mac.dmg) | macOS 13+ (Apple Silicon) |
| **Android** | [**LiveSub.apk**](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub.apk) | Android 10+ (API 29+, `arm64-v8a`) |

### 🌐 Supported Languages

| Platform | Speech Recognition (Input) | Target Translation (Output) | App UI |
| :--- | :--- | :--- | :--- |
| **macOS** | English, Japanese (日本語), Korean (한국어), Chinese (中文), French (Français), German (Deutsch), Spanish (Español) | Simplified Chinese, Traditional Chinese, English, Japanese, Korean, French, German, Spanish | English, 简体中文 |
| **Android** | Auto-detect via **SenseVoice Small** (ZH/EN/JA/KO/YUE) or **Whisper** (99 languages) | 12 built-in presets (ZH, EN, JA, KO, VI, TH, ID, FR, DE, ES, RU, AR) + **Follow System (59+ languages)** | English, 简体中文 |

### ✨ What's New in v5.2.0
- **Telegram `TinyASR · 30MB` Offline Engine (Apache 2.0)**: Ultra-lightweight ~30 MB quantized INT4 streaming speech-to-text with built-in Silero VAD & punctuation — now the recommended default offline engine on Android and available on macOS (`1.2 MB` native DMG, still zero virtual audio driver!). *(Read the maker's note on X: [Why we integrated Telegram TinyASR](https://x.com/MagNornsX/status/2138065353209155720))*
- **Simplified 3-Tab Minimalist UI**: Consolidated navigation into **Home · Notes · Settings**, moving Engines, Appearance, and About into clean collapsible cards.
- **macOS Menu Bar Right-Click Menu**: Right-click the LiveSub menu bar icon to start/stop live subtitles, open the popover, or quit in one click.
- **In-App Update Changelog Dialog**: View full release notes before updating on both Android & macOS. Christmas snowfall is now off by default (toggleable anytime in Settings).

### macOS First-Launch Guide
1. Open `LiveSub-Mac.dmg` and drag `LiveSub.app` into `Applications`.
2. Because LiveSub is 100% free & open-source without a paid \$99/yr Apple notarization certificate yet, go to **System Settings → Privacy & Security → Open Anyway** (or run `xattr -cr /Applications/LiveSub.app` in **Terminal**).
3. Click **Tap to Start** and allow **Screen & System Audio Recording** and **Microphone / Speech Recognition**.

<details open>
<summary><b>📸 Step-by-Step macOS Install & Permission Screenshots / macOS 安装与授权图文指南</b></summary>
<br/>
<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/mac-1-dmg.jpg" alt="Step 1: Drag LiveSub.app to Applications" width="100%" /><br/>
      <sub><b>Step 1</b> · Drag <code>LiveSub.app</code> to <code>Applications</code></sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/mac-2-open-anyway.jpg" alt="Step 2: Privacy & Security -> Open Anyway" width="100%" /><br/>
      <sub><b>Step 2</b> · Privacy & Security → <b>Open Anyway（仍要打开）</b></sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/mac-3-confirm-open.png" alt="Step 3: Confirm Open Anyway" width="85%" /><br/>
      <sub><b>Step 3</b> · Confirm <b>Open Anyway（仍要打开）</b></sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/mac-4-screen-audio-perm.jpg" alt="Step 4: Allow Screen & System Audio Recording" width="85%" /><br/>
      <sub><b>Step 4</b> · Allow <b>Screen & System Audio（允许）</b></sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/mac-5-mic-perm.jpg" alt="Step 5: Enable Microphone permission for LiveSub" width="100%" /><br/>
      <sub><b>Step 5</b> · Enable <b>Microphone（麦克风权限）</b></sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/mac-6-overlay-en.png" alt="Step 6: Floating subtitle bar ready" width="100%" /><br/>
      <sub><b>Step 6</b> · Ready! Play YouTube / X Space</sub>
    </td>
  </tr>
</table>
</details>

### FAQ (English)
- **Does LiveSub require Root on Android?**  
  No. LiveSub uses Android's official `AudioPlaybackCapture` API (Android 10+ / API 29+) to capture internal app audio with zero Root required.
- **Does LiveSub for Mac require BlackHole or a virtual audio driver?**  
  No. It uses Apple's native `ScreenCaptureKit` to capture internal system audio directly — even with your speaker muted or headphones plugged in.
- **Does it capture internal audio on YouTube, X Spaces, and Twitch?**  
  Yes. On macOS it captures all system audio universally; on Android it captures internal media audio natively and provides a 1-tap `SYS ⇄ MIC` toggle on the floating bar for apps that restrict playback capture.
- **Is LiveSub completely free to use?**  
  Yes. Both local speech recognition and built-in multi-route translation work out of the box with zero API keys or subscriptions. You can optionally add your own DeepSeek / OpenAI / Gemini / Claude API key for Hybrid Polish.

### Build From Source
* **macOS (Apple Silicon + Command Line Tools)**: `bash macos/build_app.sh`
* **Android (JDK 17 + Gradle 8.7)**: `gradle assembleDebug`

---

## 简体中文

**LiveSub** 是一款免费开源的 **实时字幕 / 内录同声传译 / 悬浮双语翻译工具**，现已全面支持 **macOS（仅 762 KB 免虚拟声卡）+ Android（免 Root）双端**——专为 **YouTube、X Space、Twitch、B站/生肉视频（Anime / VTuber）、外语直播、播客、Zoom 会议与网课** 打造。

区别于只能麦克风外放收音的字幕工具，LiveSub 原生支持**系统内录字幕**（戴耳机、静音都能精准识别），内置 **SenseVoice + Whisper 双离线语音引擎**、**BYOK 大模型混合润色（DeepSeek / ChatGPT / Gemini / Claude）**与**本地双语笔记自动沉淀**。

**100% 开源（MIT）· 离线免费 · 无后端服务器 · 密钥与双语笔记仅存本地 · 零广告**

### ✨ v5.2.0 重磅更新亮点
- **率先接入 Telegram `TinyASR · 30MB` 超轻量离线流式引擎（Apache 2.0）**：仅约 30 MB 极速下载、46 MB 极低内存，自带 Silero VAD 抗噪与自动标点——Android 端设为默认首推离线引擎，macOS 端默认内置 Apple 神经引擎并支持一键切换满速下载 TinyASR（`1.2 MB` 原生 `.dmg`，依然免装任何虚拟声卡）。*（相关背景分享：[𝕏 关于 Telegram TinyASR 开源转 Apache 2.0 的帖子 ›](https://x.com/MagNornsX/status/2138065353209155720)）*
- **极简 3-Tab 架构重构（主页 / 笔记 / 设置）**：将低频「引擎」收进设置页顶部折叠卡，干掉重复云端配置层，并加入新手防懵引导；外观与关于同样默认折叠收纳。
- **Mac 菜单栏右键快捷菜单**：右键点击顶部 LiveSub 图标，直接一键启停字幕、打开面板或退出。
- **新增应用内更新日志弹窗**：后续版本更新前可先查看完整更新要点；圣诞雪花改为默认关闭（设置中随时可开）。

### 💻 LiveSub for Mac（macOS 13+ Apple Silicon 原生版）
- **极致轻量（`762 KB` `.dmg`）**：纯原生 Swift 编写，常驻 Mac 顶部菜单栏，不占 Dock 栏，点开即见极简黑白大圆钮 + 4-Tab 控制面板。
- **零虚拟声卡原生系统内录（`ScreenCaptureKit`）**：直接抓取 Mac 全系统音频——**就算把电脑外放调成彻底静音（🔇）或插着有线/蓝牙耳机，照样满音量精准出中文字幕**。
- **Apple 神经引擎流式识别（0 元 · 0 额外下载）**：直接调用 Apple 芯片本地神经引擎实时流式转文字，搭配内置免 Key 多路极速翻译，开箱秒出中文；也支持开启 **混合润色模式** 接入 DeepSeek / ChatGPT / Gemini / Claude。
- **电影级置顶悬浮字幕窗**：原生无边框毛玻璃 `NSPanel`，不抢键盘焦点、跨全屏视频置顶、支持 120Hz 任意拖拽与四边缩放、滚轮回看历史字幕、自动保存本地双语笔记。

#### Mac 下载与首次打开说明
* **一键直下 `.dmg`**：[LiveSub-Mac.dmg（762 KB）](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub-Mac.dmg)
* **国内加速直下**：[国内加速通道下载 LiveSub-Mac.dmg](https://ghfast.top/https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub-Mac.dmg)
* **首次安装小贴士**：
  1. 双击 `.dmg`，将 `LiveSub.app` 拖入右侧 `Applications`（应用程序）文件夹。
  2. 因项目完全开源免费、暂未购买苹果 \$99/年商业公证签名，首次打开若提示“无法验证开发者”或“已损坏”，在「终端」执行以下一行命令即可永久放行：
     ```bash
     xattr -cr /Applications/LiveSub.app
     ```
  3. 首次点击「点击启动」时，按引导勾选「语音识别」与「屏幕录制与系统录音」权限即可使用。

### 📱 LiveSub for Android（Android 10+ 极简版）
- **0 元本地免费离线模型 + 零等待免 Key 翻译**：
  - 内置 **Sherpa-ONNX** 端侧推理引擎，按需下载 `SenseVoice Small (~228 MB)`、`Whisper Tiny (~75 MB)`、`Whisper Base (~145 MB)`；
  - 自动兼容国行小米/华为/OV 等受限网络环境，支持 **59+ 目标语言** 秒出译文。
- **多厂商云端 BYOK + 混合省钱润色模式（省 95% 费用）**：支持 DeepSeek / ChatGPT / Gemini / Claude / 自定义中转站。
- **交互悬浮窗 + 自动双语笔记**：上下滑看历史、左下角自由缩放、右下角一键 `内录 ⇄ 麦克风` 热切与暂停、应用内一键进度条直装覆盖更新。

#### Android 免登录一键下载
* **直链下载 `.apk`**：[LiveSub.apk](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub.apk)
* **国内加速直下**：[国内加速通道下载 LiveSub.apk](https://ghfast.top/https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub.apk)

### 常见问题（FAQ）
- **Mac 版需要装 BlackHole 虚拟声卡吗？**  
  完全不需要。LiveSub 直接调用 macOS 原生 `ScreenCaptureKit` 抓取系统音频，插耳机或电脑静音都能正常实时出字幕。
- **完全免费吗？需要自己买 API Key 吗？**  
  开箱即用完全免费，无需任何 API Key。如果你追求更地道的口语/专业术语润色，也可以在「引擎」页填自己的 DeepSeek / ChatGPT / Gemini / Claude 密钥开启混合润色模式。

---

### 💬 Feedback & Feature Requests / 问题反馈与功能建议

- **Bug Reports & Feature Requests**: Open a [GitHub Issue](https://github.com/MagNorns/LiveSub/issues)
- **Ideas, Q&A & Community**: Join [GitHub Discussions](https://github.com/MagNorns/LiveSub/discussions)
- **Quick Chat / Updates**: Follow or mention [@MagNornsX on 𝕏](https://x.com/MagNornsX)

