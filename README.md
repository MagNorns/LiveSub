# LiveSub - 极简轻量直播实时悬浮字幕 (Android)

LiveSub 是一款专为看直播场景打造的极简、低延迟 Android 实时翻译字幕应用。全程仅需一个 DeepSeek 官方 API Key，即可同时完成**语音识别（ASR）**与**口语上下文翻译（Chat Completions）**。

---

## 🌟 核心特性与技术亮点

1. **极致轻量（无 Compose，体积 < 5MB）**：
   - 纯传统 View + ViewBinding，杜绝 Jetpack Compose 重型运行时与 Service 生命周期黑屏崩溃问题。
   - 依赖极简：仅引入 OkHttp3 + 协程 + 原生 `org.json`，无 Retrofit 等庞大依赖。
2. **官方 DeepSeek API 严格契约**：
   - **ASR**：`POST {BaseUrl}/v1/tools/asr`（单文件二进制 `file`，WAV 16000Hz 16-bit PCM 单声道，自动检测 21 种语言）。
   - **Chat**：`POST {BaseUrl}/chat/completions`（附带上一句原文与译文连贯上下文，低延迟流式/单次精简输出）。
3. **Android 14+ 深度适配与防闪退机制**：
   - 清单中声明完整的 `mediaProjection|microphone` 服务类型。
   - 前台服务中严格执行**“先 `startForeground`，再 `getMediaProjection`”**，彻底解决 Android 14+ 报 `SecurityException` 崩溃的痛点。
   - 系统内录调用无参 `createScreenCaptureIntent()`，支持原生勾选**“单个应用”**绑定特定直播间（如抖音、YouTube、Bilibili、Twitch 等）。
   - 注册 `MediaProjection.Callback`，用户在通知栏关闭投射或直播 App 退出时，自动销毁浮窗并优雅退出，杜绝“僵尸悬浮窗”。
4. **省费断句与防积压调度（AudioChunker）**：
   - 实时计算 RMS 音量；在人声出现后若静音持续 600ms 且片段满 1.5s，或片段录满 5.0s 自动在内存打出标准 44 字节 WAV 头切片发送。
   - 丢弃全程静音或短于 0.8s 的碎音，显著节省 API 调用费用。
   - 协程 Channel 限制容量为 2，积压时自动丢弃旧片段，保证始终展示最新直播画面。
5. **云端 CI/CD 自动打包**：
   - 包含 `.github/workflows/build.yml`，使用 `gradle/actions/setup-gradle@v4` 指定 Gradle 8.7，无需本地预置二进制 wrapper，推送即产出 APK。

---

## 📱 界面与功能配置

- **DeepSeek API Key**：密码输入框，保存在本地 `SharedPreferences`。
- **Base URL**：默认 `https://api.deepseek.com`，可替换中转 API 地址。
- **翻译模型**：默认 `deepseek-chat`。
- **自定义 System Prompt**：预置高准确度的口语翻译指令，支持自定义。
- **音源切换**：
  - `系统内录（可选单个直播应用）`：捕获 App 原生音频，不受环境噪音干扰。
  - `麦克风收音`：防部分直播应用禁用系统内录时的备用兜底模式。
- **字幕模式**：
  - `仅显示中文`
  - `原文 + 中文双语`
- **悬浮窗样式**：
  - 字号调节：`12sp` - `24sp`
  - 透明度调节：`20%` - `90%`
  - 支持单指拖动任意位置、右上角点击快速关闭，展示最新 2 句滚动字幕。

---

## 🚀 云端构建与本地运行

### GitHub Actions 云端打包
代码推送到 GitHub `main` 分支后，会自动触发 GitHub Actions 编译，在 Actions 任务产物（Artifacts）中即可直接下载 `LiveSub-debug-apk`。

### 本地编译（如安装了 JDK 17 与 Gradle）
```bash
gradle assembleDebug
# 输出路径：app/build/outputs/apk/debug/app-debug.apk
```
