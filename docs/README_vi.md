<div align="center">

# LiveSub ❄️

**Ứng dụng dịch phụ đề nổi thời gian thực (Live Captions) miễn phí & mã nguồn mở cho macOS và Android**

[![macOS](https://img.shields.io/badge/macOS-13%2B%20Apple%20Silicon%20(762KB)-09090B?style=flat-square)](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub-Mac.dmg)
[![Android](https://img.shields.io/badge/Android-10%2B%20(No%20Root)-09090B?style=flat-square)](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub.apk)
[![License: MIT](https://img.shields.io/badge/License-MIT-10B981?style=flat-square)](../LICENSE)
[![Christmas Edition](https://img.shields.io/badge/v5.1.1-Christmas%20Snowfall%20❄️-27272A?style=flat-square)](https://github.com/MagNorns/LiveSub/releases/latest)

[English](../README.md#english) · [简体中文](../README.md#简体中文) · **Tiếng Việt** · [日本語](README_ja.md) · [한국어](README_ko.md) · [Español](README_es.md) · [Tải xuống](https://github.com/MagNorns/LiveSub/releases/latest)

<br/>

<img src="screenshots/livestream-demo.png" alt="LiveSub — Dịch phụ đề song ngữ thời gian thực nổi trên livestream YouTube" width="90%" />

</div>

---

## LiveSub là gì?

**LiveSub (`MagNorns/LiveSub`)** là ứng dụng **tạo phụ đề trực tiếp (Live Captions) và dịch song ngữ thời gian thực** hoàn toàn **miễn phí, siêu nhẹ, mã nguồn mở (MIT)** cho **macOS và Android (không cần Root)** — thiết kế riêng để xem **YouTube, X Spaces, Twitch, Anime / video không có phụ đề, Podcast, họp Zoom và học trực tuyến**.

**100% Mã nguồn mở (MIT) · Không có máy chủ trung gian · Lưu API Key & ghi chú song ngữ ngay trên máy · Không quảng cáo**

### Tải xuống trực tiếp (Không cần đăng nhập)

| Nền tảng | Liên kết tải trực tiếp | Yêu cầu hệ thống |
| :--- | :--- | :--- |
| **macOS** | [**LiveSub-Mac.dmg (762 KB)**](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub-Mac.dmg) | macOS 13+ (Apple Silicon) |
| **Android** | [**LiveSub.apk**](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub.apk) | Android 10+ (API 29+, `arm64-v8a`, không cần Root) |

### Tính năng nổi bật (Phiên bản Giáng sinh v5.1.1 ❄️)
- **Bản macOS siêu nhẹ (chỉ `762 KB`, thuần Swift)**: Dùng `ScreenCaptureKit` thu âm thanh hệ thống trực tiếp — **không cần cài BlackHole hay driver âm thanh ảo**, vẫn chạy mượt ngay cả khi tắt tiếng loa ngoài hoặc đang đeo tai nghe.
- **Bản Android không cần Root + hỗ trợ dịch sang Tiếng Việt**: Thu âm thanh nội bộ ứng dụng (`AudioPlaybackCapture`), tích hợp mô hình nhận diện giọng nói offline **Sherpa-ONNX** (`SenseVoice Small` / `Whisper`) và dịch trực tiếp sang **Tiếng Việt** cùng 59+ ngôn ngữ khác.
- **Miễn phí hoàn toàn + Tùy chọn AI Hybrid Polish**: Dùng ngay không cần API Key; nếu muốn bản dịch mượt mà hơn, có thể nhập API Key cá nhân (DeepSeek / ChatGPT / Gemini / Claude) và tự động lưu ghi chú song ngữ.
- **❄️ Hiệu ứng tuyết rơi Giáng sinh**: Nhẹ nhàng, không che chữ, bật/tắt tùy ý trong Cài đặt.

### Hướng dẫn mở lần đầu trên macOS
1. Mở `LiveSub-Mac.dmg` và kéo `LiveSub.app` vào thư mục `Applications`.
2. Vì đây là dự án mã nguồn mở miễn phí (chưa mua chứng chỉ Apple \$99/năm), nếu macOS chặn khi mở lần đầu, hãy vào **Cài đặt hệ thống → Quyền riêng tư & Bảo mật → Vẫn mở (Open Anyway)**, hoặc chạy lệnh sau trong **Terminal**:
   ```bash
   xattr -cr /Applications/LiveSub.app
   ```
3. Bấm **Tap to Start** và cấp quyền **Ghi màn hình & âm thanh hệ thống** cùng **Micro / Nhận diện giọng nói** là xong.
