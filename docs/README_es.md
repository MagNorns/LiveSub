<div align="center">

# LiveSub ❄️

**Traductor de subtítulos flotantes en tiempo real, gratuito y de código abierto para macOS y Android**

[![macOS](https://img.shields.io/badge/macOS-13%2B%20Apple%20Silicon%20(762KB)-09090B?style=flat-square)](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub-Mac.dmg)
[![Android](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-09090B?style=flat-square)](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub.apk)
[![Christmas Edition](https://img.shields.io/badge/v5.1.1-Christmas%20Snowfall%20❄️-27272A?style=flat-square)](https://github.com/MagNorns/LiveSub/releases/latest)

[English](../README.md#english) · [简体中文](../README.md#简体中文) · [Tiếng Việt](README_vi.md) · [日本語](README_ja.md) · [한국어](README_ko.md) · **Español** · [Descargar](https://github.com/MagNorns/LiveSub/releases/latest)

<br/>

<img src="screenshots/livestream-demo.png" alt="Demo de subtítulos bilingües flotantes en vivo de LiveSub" width="90%" />

</div>

---

## ¿Qué es LiveSub?

**LiveSub** es una aplicación **gratuita, ultraligera y de código abierto** que muestra **subtítulos bilingües flotantes en tiempo real** en **macOS y Android** — ideal para **X Spaces, YouTube, Twitch, reuniones de Zoom, podcasts y cursos en línea**.

**100% Código Abierto · Sin servidor externo · Claves API y notas guardadas localmente · Sin anuncios**

### Descarga directa (sin iniciar sesión)

| Plataforma | Descarga directa | Requisitos |
| :--- | :--- | :--- |
| **macOS** | [**LiveSub-Mac.dmg (762 KB)**](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub-Mac.dmg) | macOS 13+ (Apple Silicon) |
| **Android** | [**LiveSub.apk**](https://github.com/MagNorns/LiveSub/releases/latest/download/LiveSub.apk) | Android 10+ (API 29+, `arm64-v8a`) |

### Características principales (v5.1.1 Edición de Navidad ❄️)
- **App nativa para macOS (solo `762 KB`, sin Electron)**: Escrita en Swift + SwiftUI + `ScreenCaptureKit`. Captura el audio interno del sistema **sin BlackHole ni controladores de audio virtuales** — funciona incluso con el altavoz silenciado o con auriculares.
- **Reconocimiento de voz local gratuito + traducción instantánea**: Usa Apple Neural Engine en macOS y **Sherpa-ONNX** (`SenseVoice Small` / `Whisper`) en Android. Funciona sin clave API, y opcionalmente admite pulido híbrido con DeepSeek / ChatGPT / Gemini / Claude.
- **❄️ Efecto de nieve navideña**: Partículas minimalistas activables/desactivables en Ajustes.

### Guía de primer inicio en macOS
1. Abre `LiveSub-Mac.dmg` y arrastra `LiveSub.app` a la carpeta `Applications`.
2. Como es un proyecto 100% gratuito sin certificación paga de Apple, si macOS bloquea la apertura ve a **Ajustes del Sistema → Privacidad y seguridad → Abrir de todos modos**, o ejecuta en **Terminal**:
   ```bash
   xattr -cr /Applications/LiveSub.app
   ```
3. Haz clic en **Tap to Start** y concede permisos de **Grabación de pantalla y audio del sistema** y **Micrófono / Reconocimiento de voz**.
