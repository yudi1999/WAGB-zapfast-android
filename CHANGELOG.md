# Changelog

## [0.1.0-mvp] - 2026-12-07
- **Added:** Core engine Rust (`zapfast_core`) dengan `whatsapp-rust` + UniFFI + SQLite lokal.
- **Added:** Fitur privasi & keamanan Fase 1: Ghost Mode, Freeze Last Seen, Anti-Delete pesan, View-Once Saver (`ANDROID_PHONE` pairing mode), dan App Lock (PIN SHA-256).
- **Added:** UI Android Jetpack Compose (AMOLED Crimson), QR & Pairing Code screen, Chat List, Chat Room, GB Privacy Settings, dan Foreground Service (`ZapFastService`).
- **Added:** Pipeline CI/CD GitHub Actions (`.github/workflows/build-apk.yml`) untuk cross-compile `arm64-v8a`, build signed APK, dan publish otomatis ke GitHub Releases (`v0.1.0-mvp-5`).
- **Status:** Build hijau, signed APK (49 MB) terverifikasi dan siap install di Android `arm64-v8a`.
