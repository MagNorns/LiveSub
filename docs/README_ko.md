<div align="center">

# LiveSub ❄️

**macOS & Android용 무료 오픈소스 실시간 번역 플로팅 자막 앱**

[![macOS](https://img.shields.io/badge/macOS-13%2B%20Apple%20Silicon%20(762KB)-09090B?style=flat-square)](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub-Mac.dmg)
[![Android](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-09090B?style=flat-square)](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub.apk)
[![Christmas Edition](https://img.shields.io/badge/v5.1.1-Christmas%20Snowfall%20❄️-27272A?style=flat-square)](https://github.com/MagNorns/LiveSub/releases/latest)

[English](../README.md#english) · [简体中文](../README.md#简体中文) · [Tiếng Việt](README_vi.md) · [日本語](README_ja.md) · **한국어** · [Español](README_es.md) · [다운로드](https://github.com/MagNorns/LiveSub/releases/latest)

<br/>

<img src="screenshots/livestream-demo.png" alt="LiveSub 실시간 번역 플로팅 자막 데모" width="90%" />

</div>

---

## LiveSub 소개

**LiveSub**는 **YouTube, X Spaces, Twitch, Zoom 회의, 팟캐스트, 온라인 강의**의 음성을 실시간으로 인식하고 번역해 화면 위에 플로팅 이중 자막으로 띄워주는 **무료 오픈소스 초경량** 앱입니다.

**100% 오픈소스 · 백엔드 서버 없음 · API 키 및 번역 노트 로컬 저장 · 광고 없음**

### 바로 다운로드 (로그인 불필요)

| 플랫폼 | 직접 다운로드 | 시스템 요구사항 |
| :--- | :--- | :--- |
| **macOS** | [**LiveSub-Mac.dmg (762 KB)**](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub-Mac.dmg) | macOS 13+ (Apple Silicon) |
| **Android** | [**LiveSub.apk**](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub.apk) | Android 10+ (API 29+, `arm64-v8a`) |

### 주요 기능 (v5.1.1 크리스마스 에디션 ❄️)
- **초경량 네이티브 macOS 앱 (단 `762 KB`)**: 순수 Swift + SwiftUI + `ScreenCaptureKit` 기반. **BlackHole 같은 가상 오디오 드라이버가 필요 없으며**, 스피커를 음소거하거나 이어폰을 꽂은 상태에서도 시스템 오디오를 완벽하게 인식합니다.
- **무료 로컬 음성 인식 + 즉시 번역**: macOS는 Apple Neural Engine, Android는 **Sherpa-ONNX**(`SenseVoice Small` / `Whisper`)를 사용합니다. API 키 없이 바로 번역되며 DeepSeek / ChatGPT / Gemini / Claude 하이브리드 다듬기 모드도 지원합니다.
- **❄️ 크리스마스 눈 내리는 효과**: 설정에서 언제든 켜고 끌 수 있는 미니멀한 눈송이 효과.

### macOS 최초 실행 안내
1. `LiveSub-Mac.dmg`를 열고 `LiveSub.app`을 `Applications` 폴더로 드래그합니다.
2. 완전 무료 오픈소스 프로젝트라 Apple 유료 공증이 아직 없습니다. 처음 열 때 차단되면 **시스템 설정 → 개인정보 보호 및 보안 → 확인 없이 열기**를 누르거나 터미널에서 아래 명령어를 한 번 실행하세요:
   ```bash
   xattr -cr /Applications/LiveSub.app
   ```
3. **Tap to Start**를 누르고 **화면 및 시스템 오디오 녹음**과 **음성 인식/마이크** 권한을 허용하면 바로 사용할 수 있습니다.
