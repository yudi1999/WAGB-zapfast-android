# Changelog

## [0.3.2] - 2026-12-07
- **Fixed:** Sinkronisasi penuh `HistorySync` (`remainder.pushnames` & `remainder.phone_number_to_lid_mappings`) agar seluruh nama kontak, grup, dan resolusi `@lid` langsung otomatis masuk saat pairing.
- **Status:** Build hijau (`v0.1.0-mvp-13`, 28 MB), signed APK siap install.

## [0.3.1] - 2026-12-07
- **Fixed:** Auto-hapus file sesi (`whatsapp_session.db`) dan reset ke layar QR/Pairing saat `on_logged_out`, plus banner cepat "Ketuk di sini untuk Login / QR Ulang" saat terputus.
- **Fixed:** Simpan `push_name` pengirim ke tabel `contacts` saat pesan masuk agar nama kontak langsung tampil.
- **Status:** Build hijau (`v0.1.0-mvp-12`, 28 MB), signed APK siap install.

## [0.3.0] - 2026-12-07
- **Added:** Read Receipt on Reply, Screen Blur (`Modifier.blur`), Internal DND Mode, Pin & Archive Chat (tap lama), Reply/Quote pesan, Reaksi Emoji Cepat, Scheduled Messages, dan Multi-Chat Broadcast.
- **Added:** Sinkronisasi daftar grup (`list_participating`) & kontak (`CriticalUnblockLow`) otomatis saat terhubung.
- **Optimized:** Mengaktifkan R8 shrinker (`isMinifyEnabled` + `isShrinkResources`) dan `llvm-strip` pada `libzapfast_core.so`.
- **Status:** Build hijau, signed APK terverifikasi dan siap install.

## [0.2.0] - 2026-12-07
- **Added:** Sinkronisasi riwayat chat (`HistorySync`), nama kontak (`ContactUpdate`), dan resolusi `@lid` ke nama/nomor asli.
- **Added:** Rombak total UI menjadi WhatsApp Dark Mode (`#0B141A` / `#005C4B` / `#1F2C34`) dengan Avatar, jam, unread badge, Search, Filter Chips (`Semua`, `Belum Dibaca`, `Grup`), Bottom Nav (`Chat`, `Pembaruan`, `GB Tools`), dan FAB (`+`) chat nomor baru.
- **Added:** Preview foto & View-Once langsung di dalam bubble, Inline Translate, Forward tanpa tag `Forwarded`, Quick Reply `/shortcut`, Auto-Reply (cooldown 5 menit), dan Status (Anonymous View + Anti-Delete Status).
- **Added:** Auto-skip layar pairing jika sesi sudah tersimpan.
- **Status:** Build hijau (`v0.1.0-mvp-7`, 49 MB), signed APK siap install (bisa langsung timpa versi sebelumnya).

## [0.1.0-mvp] - 2026-12-07
- **Added:** Core engine Rust (`zapfast_core`) dengan `whatsapp-rust` + UniFFI + SQLite lokal.
- **Added:** Fitur privasi & keamanan Fase 1: Ghost Mode, Freeze Last Seen, Anti-Delete pesan, View-Once Saver (`ANDROID_PHONE` pairing mode), dan App Lock (PIN SHA-256).
- **Added:** UI Android Jetpack Compose (AMOLED Crimson), QR & Pairing Code screen, Chat List, Chat Room, GB Privacy Settings, dan Foreground Service (`ZapFastService`).
- **Added:** Pipeline CI/CD GitHub Actions (`.github/workflows/build-apk.yml`) untuk cross-compile `arm64-v8a`, build signed APK, dan publish otomatis ke GitHub Releases (`v0.1.0-mvp-5`).
- **Status:** Build hijau, signed APK (49 MB) terverifikasi dan siap install di Android `arm64-v8a`.
