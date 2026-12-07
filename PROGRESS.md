# ZapFast Android — Project Progress

- [x] Inisialisasi arsitektur Rust Core (`whatsapp-rust` + UniFFI + SQLite) & Android Compose (AMOLED Crimson)
- [x] Generate permanent release keystore (`android/app/keystore.jks`)
- [x] Setup GitHub Actions Cloud APK Builder (`.github/workflows/build-apk.yml`)
- [x] Verifikasi build APK di GitHub Actions (`yudi1999/zapfast-android` -> `v0.1.0-mvp-5`)
- [x] Fase 2 (`v0.2.0`): WhatsApp Dark UI, HistorySync, ContactUpdate & `@lid` resolution, Status, Quick Reply `/shortcut`, Auto-Reply, Inline Translate, Forward tanpa tag (`v0.1.0-mvp-7`)
- [x] Fase 3 (`v0.3.0`): Read on Reply, Screen Blur, Internal DND, Pin & Archive Chat, Reply Quote, Reaksi Emoji Cepat, Scheduled Messages, Multi-Chat Broadcast, R8 + `llvm-strip` (`v0.1.0-mvp-11`)
- [x] Fix (`v0.3.1`): Auto-reset session on logout, quick relink banner, dan `push_name` contact resolution (`v0.1.0-mvp-12`)
- [x] Fix (`v0.3.2`): Full `HistorySync` (`pushnames` + `phone_number_to_lid_mappings` + auto-sync nama kontak/grup saat pairing) (`v0.1.0-mvp-13`)
