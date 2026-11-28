<div align="center">

# LiveSub

**Minimalist, Lightweight Android Real-Time Floating Subtitle Translator**  
**极简、轻量的 Android 直播实时悬浮翻译字幕工具**

[![Android](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-09090B?style=flat-square)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-1.9.24-27272A?style=flat-square)](https://kotlinlang.org)
[![BYOK & Offline](https://img.shields.io/badge/Mode-Free%20Offline%20%2B%20BYOK-10B981?style=flat-square)](#)

[English](#english) · [简体中文](#简体中文) · [𝕏 @MagNornsX](https://x.com/MagNornsX)

</div>

---

## English

**LiveSub** is an open-source, ultra-lightweight Android floating subtitle app built for watching live streams (X Spaces, YouTube, Twitch, TikTok, Bilibili, etc.) in any language. It supports **100% Free On-Device Offline Models** as well as **BYOK (Bring Your Own Key)** cloud LLMs.

### Key Features

- **100% Free On-Device Offline Mode (No API Key Required)**
  - Download quantized on-device ASR models on demand right inside the app (`SenseVoice Small ~228MB`, `Whisper Tiny ~75MB`, `Whisper Base ~145MB`) powered by **Sherpa-ONNX**.
  - Paired with **Google ML Kit On-Device Translation** supporting **59+ target languages** — automatically translates into your phone's system language (Chinese, English, Vietnamese, Japanese, Korean, French, German, Spanish, etc.).
- **Multi-Provider Cloud BYOK & Hybrid Polish Mode**
  - Supports **DeepSeek**, **ChatGPT (OpenAI)**, **Gemini (Google)**, **Claude (Anthropic)**, and **Custom OpenAI-Compatible Proxies**.
  - **Hybrid Mode (Save 95%)**: Use free local ASR for speech-to-text, and let your chosen cloud LLM polish the spoken translation.
- **Interactive Floating Subtitle Overlay**
  - Scroll up & down to review earlier sentences in the current stream without interrupting live auto-scroll.
  - Drag the top bar to move anywhere; drag the **bottom-left handle** to freely resize (dimensions remembered); tap the **bottom-right button** to pause/resume anytime; tap **top-right `×`** to stop immediately.
  - Built with pure Android Views + ViewBinding (`TYPE_APPLICATION_OVERLAY` + `FLAG_NOT_FOCUSABLE`) — zero Jetpack Compose bloat, never steals touch focus from your live stream.
- **Built-in Bilingual Stream Notes**
  - Every translated sentence is automatically persisted locally in SQLite with timestamps and original + translated text. Tap any line to copy, or copy the full transcript in one tap.
- **Android 14+ System Audio Capture**
  - Native `AudioPlaybackCapture` supporting single-app or full-screen audio capture, plus a Microphone fallback mode.
- **Monochrome Minimalist UI & EN/ZH Bilingual Interface**
  - Grok / X-inspired monochrome design with a 3-tab bottom bar (`Home` / `Engines` / `Notes`), real-time overlay style preview, and one-tap `EN / 中文` interface switch.

### Download & Install

1. Go to the [**Actions**](https://github.com/MagNorns/LiveSub/actions) tab and open the latest green ✔ **Build LiveSub APK** workflow run.
2. Scroll down to **Artifacts** and download **`LiveSub-debug-apk`**.
3. Unzip and install `app-debug.apk` on your Android 10+ device.

---

## 简体中文

**LiveSub** 是一款专为看外语直播（X Space、YouTube、Twitch、TikTok、Bilibili 等）打造的极简、轻量 Android 实时悬浮字幕工具。既支持**完全免费的端侧离线模型（0 元免 API Key）**，也支持 **BYOK（自带 API Key）** 接入主流云端大模型。

### 核心特性

- **0 元本地免费离线模式（无需配置 API Key）**
  - 内置 **Sherpa-ONNX** 端侧推理引擎，在「引擎」页按手机内存自由按需下载模型卡片：
    - **SenseVoice Small (~228 MB)**：阿里开源 int8 量化，中/英/日/韩/粤 5 语种自动识别，速度极快；
    - **Whisper Tiny (~75 MB)**：超省内存与电量，适合老机型及英文直播；
    - **Whisper Base (~145 MB)**：99 种语言，欧美语种与口音准确度更高。
  - 配套 **Google ML Kit 端侧离线翻译**，原生支持 **59+ 目标语言**，默认自动跟随手机系统语言。
- **多厂商云端 BYOK + 混合省钱润色模式**
  - 支持 **DeepSeek**、**ChatGPT (OpenAI)**、**Gemini (Google)**、**Claude (Anthropic)** 及任意 **OpenAI 兼容自定义中转站**，各厂商独立记忆配置。
  - **混合润色模式（省 95% 费用）**：本地免费语音转文字 + 指定任意一家已配 Key 的云端大模型做口语润色。
- **高交互悬浮字幕窗**
  - **上下滑动看历史**：手指直接在浮窗内上下翻看本场历史发言，自动贴底且不打断上翻阅读；
  - **左下角自由缩放**：拖大拖小并自动记忆尺寸；
  - **右下角一键暂停/继续**：随时暂停停止计费；
  - **右上角 `×` 立即关闭**：一键释放服务与录音。
- **内嵌双语历史笔记**
  - 底部「笔记」Tab 自动以双语笔记形式按时间戳保存每场直播记录，支持点击单句复制或一键复制全文。
- **Android 14+ 深度适配**
  - 支持原生系统内录（可选“整个屏幕”或“单个直播应用”）+ 麦克风收音兜底；纯传统 View + ViewBinding，无 Compose 体积负担。
- **Grok / X 极简黑白美学 + 全球双语界面**
  - 主页右上角一键切换 **中文 / EN**，自带**实时悬浮窗样式微预览**与**全球目标翻译语言选择器**。

### 下载与安装

1. 打开仓库顶部的 [**Actions**](https://github.com/MagNorns/LiveSub/actions) 页面，点击最新一次绿色 ✔ 的 **Build LiveSub APK** 记录；
2. 拉到页面最底部的 **Artifacts**，点击下载 **`LiveSub-debug-apk`**；
3. 解压得到 `app-debug.apk`，安装到 Android 10+ 手机即可使用。

> **本地编译（需 JDK 17 + Gradle 8.7）**：
> ```bash
> gradle assembleDebug
> # 输出路径：app/build/outputs/apk/debug/app-debug.apk
> ```
