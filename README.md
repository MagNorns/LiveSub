<div align="center">

# LiveSub ❄️

**Minimalist, Lightweight Real-Time Floating Subtitle Translator for Android & macOS**  
**极简、轻量的 Android & macOS 双端直播实时悬浮翻译字幕工具**

[![Android](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-09090B?style=flat-square)](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub.apk)
[![macOS](https://img.shields.io/badge/macOS-13%2B%20Apple%20Silicon%20(762KB)-09090B?style=flat-square)](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub-Mac.dmg)
[![BYOK & Offline](https://img.shields.io/badge/Mode-Free%20Local%20%2B%20BYOK-10B981?style=flat-square)](#)
[![Christmas Edition](https://img.shields.io/badge/v5.1.0-Christmas%20Snowfall%20❄️-27272A?style=flat-square)](https://github.com/MagNorns/LiveSub/releases/latest)

[简体中文](#简体中文) · [English](#english) · [Direct Download / 一键下载](https://github.com/MagNorns/LiveSub/releases/latest) · [𝕏 @MagNornsX](https://x.com/MagNornsX)

<br/>

<table>
  <tr>
    <td align="center" width="58%">
      <img src="docs/screenshots/macos-overlay.png" alt="LiveSub for Mac 圣诞雪花悬浮字幕条" width="100%" /><br/>
      <sub><b>macOS 版（762 KB）</b> · 电影级毛玻璃雪花悬浮字幕（静音/插耳机同样可用）</sub>
    </td>
    <td align="center" width="42%">
      <img src="docs/screenshots/android-christmas.png" alt="LiveSub for Android 极简单按钮主页与圣诞飘雪浮窗" width="230" /><br/>
      <sub><b>Android 版</b> · 极简单按钮主页 + 圣诞柔和飘雪悬浮窗</sub>
    </td>
  </tr>
</table>

</div>

---

## 简体中文

**LiveSub** 是一款专为听外语 **X Space、看 YouTube、Twitch、Zoom 会议、播客与网课** 打造的开源免费实时悬浮字幕工具，现已全面支持 **Android + macOS 双端**。

**100% 开源 · 无后端服务器 · 密钥与双语笔记仅存本地 · 零隐私收集**

### ❄️ v5.1.0 圣诞限定更新亮点
- **全新 macOS 原生版上线（安装包仅 `762 KB`！）**：纯原生 Swift + SwiftUI + `ScreenCaptureKit` 打造，Apple 芯片零延迟同声字幕，无需安装任何虚拟声卡。
- **🎄 圣诞雪花纷飞氛围**：主页与深色悬浮字幕弹窗均内置极简低功耗柔和雪花与六角冰晶粒子（不遮挡白字阅读，支持在「设置」页一键开关）。
- **极简视觉再打磨**：双端浮窗右下角升级为纯白线性矢量 `内录 ⇄ 麦克风` 热切胶囊，Android 端去除底栏长按气泡，并内置应用内自动检测新版本提示。

---

### 💻 LiveSub for Mac（macOS 13+ Apple Silicon 原生版）

- **极致轻量（`762 KB` `.dmg`）**：纯原生 Swift 编写，常驻 Mac 顶部菜单栏，不占 Dock 栏，点开即见和安卓一脉相承的极简黑白大圆钮 + 4-Tab 控制面板。
- **零虚拟声卡原生系统内录（`ScreenCaptureKit`）**：直接抓取 Mac 全系统音频——**就算把电脑外放调成彻底静音（🔇）或插着有线/蓝牙耳机，照样满音量精准出中文字幕**，上班摸鱼听外语 X Space / 看无字幕 YouTube 神器！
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

---

### 📱 LiveSub for Android（Android 10+ 极简版）

- **0 元本地免费离线模型 + 零等待免 Key 翻译**：
  - 内置 **Sherpa-ONNX** 端侧推理引擎，按需下载 `SenseVoice Small (~228 MB)`、`Whisper Tiny (~75 MB)`、`Whisper Base (~145 MB)`；
  - 自动兼容国行小米/华为/OV 等受限网络环境，支持 **59+ 目标语言** 秒出译文。
- **多厂商云端 BYOK + 混合省钱润色模式（省 95% 费用）**：支持 DeepSeek / ChatGPT / Gemini / Claude / 自定义中转站。
- **交互悬浮窗 + 自动双语笔记**：上下滑看历史、左下角自由缩放、右下角一键 `内录 ⇄ 麦克风` 热切与暂停、应用内一键进度条直装覆盖更新。

#### Android 免登录一键下载
* **直链下载 `.apk`**：[LiveSub.apk](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub.apk)
* **国内加速直下**：[国内加速通道下载 LiveSub.apk](https://ghfast.top/https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub.apk)

---

## English

**LiveSub** is an open-source, ultra-lightweight real-time floating subtitle translator for **Android & macOS** — built for X Spaces, YouTube, Twitch, Zoom meetings, and podcasts.

**100% Open Source · Zero Backend Server · Keys & Bilingual Notes Stored Locally**

### ❄️ What's New in v5.1.0 (Christmas Edition)
- **Native macOS Edition (`762 KB` DMG!)**: Pure Swift + SwiftUI + `ScreenCaptureKit` Menu Bar app for Apple Silicon Macs (macOS 13+). Captures system audio natively with **zero virtual audio drivers** — works even when your Mac speaker is muted or using wired/Bluetooth headphones! Powered by Apple Neural Engine streaming ASR + free translation + optional DeepSeek / ChatGPT / Gemini / Claude Hybrid Polish.
- **🎄 Subtle Christmas Snowfall Ambiance**: Delicate low-CPU drifting snow particles on both Home & the floating subtitle overlay (toggleable anytime in Settings).
- **Refined Monochrome UI**: Pure white linear vector `SYS ⇄ MIC` toggle pill on both Android & macOS, built-in update notifications, and clean bilingual session notes.

### Download (No Login Required)

| Platform | Direct Download | Requirements |
| :--- | :--- | :--- |
| **macOS** | [**LiveSub-Mac.dmg (762 KB)**](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub-Mac.dmg) | macOS 13+ (Apple Silicon) |
| **Android** | [**LiveSub.apk**](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub.apk) | Android 10+ (API 29+, `arm64-v8a`) |

> **macOS Gatekeeper Tip**: Because LiveSub is 100% free & open-source without a paid Apple notarization certificate yet, drag `LiveSub.app` to `/Applications` and run `xattr -cr /Applications/LiveSub.app` once if macOS prompts on first launch.

### Build From Source
* **Android (JDK 17 + Gradle 8.7)**: `gradle assembleDebug`
* **macOS (Apple Silicon + Command Line Tools)**: `bash macos/build_app.sh`
