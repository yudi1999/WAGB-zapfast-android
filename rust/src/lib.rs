mod db;

use db::{
    AutoReplyRule, ChatMessage, ChatSummary, LocalStore, PrivacyConfig, QuickReplyItem,
    ScheduledMessageItem, StatusItem,
};
use log::{error, info};
use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use tokio::runtime::Runtime;
use wacore::history_sync::{HistorySyncStream, MAX_DECOMPRESSED};
use wacore::proto_helpers::MessageExt;
use wacore::store::DevicePropsOverride;
use wacore::types::events::Event;
use waproto::whatsapp as wa;
use waproto::whatsapp::device_props::PlatformType;
use waproto::whatsapp::message::protocol_message::Type as ProtocolType;
use whatsapp_rust::download::DownloadLimits;
use whatsapp_rust::pair_code::PairCodeOptions;
use whatsapp_rust::prelude::*;
use whatsapp_rust::PresencePolicy;

uniffi::setup_scaffolding!();

#[uniffi::export(with_foreign)]
pub trait EngineCallback: Send + Sync {
    fn on_qr_code(&self, qr: String);
    fn on_pairing_code(&self, code: String);
    fn on_connected(&self, phone_jid: String);
    fn on_logged_out(&self, reason: String);
    fn on_message_update(&self, chat_jid: String);
    fn on_error(&self, message: String);
}

#[derive(uniffi::Object)]
pub struct ZapFastEngine {
    data_dir: PathBuf,
    store: Arc<LocalStore>,
    runtime: Runtime,
    privacy: Arc<Mutex<PrivacyConfig>>,
    client: Arc<Mutex<Option<Arc<Client>>>>,
    callback: Arc<Mutex<Option<Arc<dyn EngineCallback>>>>,
    auto_reply_cooldown: Arc<Mutex<HashMap<String, i64>>>,
}

#[uniffi::export]
impl ZapFastEngine {
    #[uniffi::constructor]
    pub fn new(data_dir: String) -> Self {
        let _ = android_logger::init_once(
            android_logger::Config::default()
                .with_max_level(log::LevelFilter::Info)
                .with_tag("ZapFastCore"),
        );

        let dir = PathBuf::from(&data_dir);
        let _ = std::fs::create_dir_all(dir.join("view_once"));
        let local_db = LocalStore::open(&dir.join("zapfast_local.db"))
            .expect("Failed to open local SQLite DB");
        let privacy = local_db.load_privacy();

        let runtime = tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .enable_all()
            .build()
            .expect("Failed to build Tokio runtime");

        Self {
            data_dir: dir,
            store: Arc::new(local_db),
            runtime,
            privacy: Arc::new(Mutex::new(privacy)),
            client: Arc::new(Mutex::new(None)),
            callback: Arc::new(Mutex::new(None)),
            auto_reply_cooldown: Arc::new(Mutex::new(HashMap::new())),
        }
    }

    pub fn has_saved_session(&self) -> bool {
        let p = self.data_dir.join("whatsapp_session.db");
        std::fs::metadata(&p).map(|m| m.len() > 4096).unwrap_or(false)
    }

    pub fn logout(&self) {
        *self.client.lock().unwrap() = None;
        let _ = std::fs::remove_file(self.data_dir.join("whatsapp_session.db"));
        let _ = std::fs::remove_file(self.data_dir.join("whatsapp_session.db-wal"));
        let _ = std::fs::remove_file(self.data_dir.join("whatsapp_session.db-shm"));
    }

    pub fn set_callback(&self, cb: Arc<dyn EngineCallback>) {
        *self.callback.lock().unwrap() = Some(cb);
    }

    pub fn get_privacy(&self) -> PrivacyConfig {
        self.privacy.lock().unwrap().clone()
    }

    pub fn update_privacy(&self, config: PrivacyConfig) {
        *self.privacy.lock().unwrap() = config.clone();
        if let Err(e) = self.store.save_privacy(&config) {
            error!("Failed to persist privacy config: {e}");
        }
    }

    pub fn get_chats(&self) -> Vec<ChatSummary> {
        self.store.list_chats()
    }

    pub fn get_messages(&self, chat_jid: String) -> Vec<ChatMessage> {
        self.store.list_messages(&chat_jid)
    }

    pub fn start_session(&self, phone_number: Option<String>) {
        let data_dir = self.data_dir.clone();
        let store = self.store.clone();
        let privacy_arc = self.privacy.clone();
        let client_slot = self.client.clone();
        let cb_slot = self.callback.clone();
        let cooldown_arc = self.auto_reply_cooldown.clone();

        self.runtime.spawn(async move {
            let session_path = data_dir.join("whatsapp_session.db");
            let session_str = session_path.to_string_lossy().to_string();
            let wa_store = match SqliteStore::open(&session_str).await {
                Ok(s) => s,
                Err(e) => {
                    if let Some(cb) = cb_slot.lock().unwrap().as_ref() {
                        cb.on_error(format!("Session DB error: {e}"));
                    }
                    return;
                }
            };

            let cfg = privacy_arc.lock().unwrap().clone();
            let presence_policy = if cfg.ghost_mode || cfg.freeze_last_seen {
                PresencePolicy::Manual
            } else {
                PresencePolicy::Automatic
            };

            let mut builder = Bot::builder()
                .with_backend(wa_store)
                .with_presence_policy(presence_policy);

            if cfg.android_pairing_mode {
                builder = builder.with_device_props(
                    DevicePropsOverride::new()
                        .with_os("Android")
                        .with_platform_type(PlatformType::ANDROID_PHONE),
                );
            }

            if let Some(phone) = phone_number.filter(|p| !p.trim().is_empty()) {
                builder = builder.with_pair_code(PairCodeOptions {
                    phone_number: phone.trim().to_string(),
                    ..Default::default()
                });
            }

            let cb_qr = cb_slot.clone();
            builder = builder.on_qr_code(move |code, _timeout| {
                let cb_qr = cb_qr.clone();
                async move {
                    if let Some(cb) = cb_qr.lock().unwrap().as_ref() {
                        cb.on_qr_code(code);
                    }
                }
            });

            let cb_pair = cb_slot.clone();
            builder = builder.on_pair_code(move |code, _timeout| {
                let cb_pair = cb_pair.clone();
                async move {
                    if let Some(cb) = cb_pair.lock().unwrap().as_ref() {
                        cb.on_pairing_code(code);
                    }
                }
            });

            let cb_conn = cb_slot.clone();
            let client_conn = client_slot.clone();
            let store_conn = store.clone();
            builder = builder.on_connected(move |client| {
                let cb_conn = cb_conn.clone();
                let client_conn = client_conn.clone();
                let store_conn = store_conn.clone();
                async move {
                    *client_conn.lock().unwrap() = Some(client.clone());
                    if let Some(cb) = cb_conn.lock().unwrap().as_ref() {
                        cb.on_connected("Terhubung".to_string());
                    }
                    // Sinkronkan nama semua grup & kontak dari HP saat terhubung
                    let client_sync = client.clone();
                    let store_sync = store_conn.clone();
                    let cb_sync = cb_conn.clone();
                    tokio::spawn(async move {
                        if let Ok(groups) = client_sync.groups().list_participating().await {
                            for g in groups {
                                store_sync.upsert_chat_meta(
                                    &g.id.to_string(),
                                    g.subject.as_deref().unwrap_or(""),
                                    0,
                                    0,
                                );
                            }
                            if let Some(cb) = cb_sync.lock().unwrap().as_ref() {
                                cb.on_message_update(String::new());
                            }
                        }
                        let _ = client_sync
                            .resync_app_state(
                                [whatsapp_rust::WAPatchName::CriticalUnblockLow],
                                whatsapp_rust::AppStateResyncMode::Snapshot,
                            )
                            .await;
                    });
                    // Scheduled Messages Loop (cek tiap 10 detik)
                    let client_sched = client.clone();
                    let store_sched = store_conn.clone();
                    let cb_sched = cb_conn.clone();
                    tokio::spawn(async move {
                        loop {
                            tokio::time::sleep(std::time::Duration::from_secs(10)).await;
                            let now = std::time::SystemTime::now()
                                .duration_since(std::time::UNIX_EPOCH)
                                .map(|d| d.as_secs() as i64)
                                .unwrap_or(0);
                            let due = store_sched.pop_due_scheduled_messages(now);
                            for item in due {
                                if let Ok(jid) = item.chat_jid.parse::<Jid>() {
                                    if let Ok(sent) = client_sched
                                        .send_message(jid, wa::Message::text(&item.body))
                                        .await
                                    {
                                        let rec = ChatMessage {
                                            id: sent.message_id.to_string(),
                                            chat_jid: item.chat_jid.clone(),
                                            sender_jid: "me".to_string(),
                                            sender_name: "Saya".to_string(),
                                            body: item.body,
                                            timestamp: now,
                                            is_from_me: true,
                                            is_deleted_by_sender: false,
                                            is_view_once: false,
                                            media_path: None,
                                        };
                                        let _ = store_sched.upsert_message(&rec);
                                        if let Some(cb) = cb_sched.lock().unwrap().as_ref() {
                                            cb.on_message_update(item.chat_jid);
                                        }
                                    }
                                }
                            }
                        }
                    });
                }
            });

            let cb_out = cb_slot.clone();
            let dir_out = data_dir.clone();
            let client_out = client_slot.clone();
            builder = builder.on_logged_out(move |_info| {
                let cb_out = cb_out.clone();
                let dir_out = dir_out.clone();
                let client_out = client_out.clone();
                async move {
                    *client_out.lock().unwrap() = None;
                    let _ = std::fs::remove_file(dir_out.join("whatsapp_session.db"));
                    let _ = std::fs::remove_file(dir_out.join("whatsapp_session.db-wal"));
                    let _ = std::fs::remove_file(dir_out.join("whatsapp_session.db-shm"));
                    if let Some(cb) = cb_out.lock().unwrap().as_ref() {
                        cb.on_logged_out("Sesi terputus / logout".to_string());
                    }
                }
            });

            let store_ev = store.clone();
            let cb_ev = cb_slot.clone();
            builder = builder.on_event(move |event, _client| {
                let store_ev = store_ev.clone();
                let cb_ev = cb_ev.clone();
                async move {
                    match event.as_ref() {
                        Event::ContactUpdate(update) => {
                            if let (Some(lid), Some(pn)) =
                                (&update.action.lid_jid, &update.action.pn_jid)
                            {
                                store_ev.learn_lid_pair(lid, pn);
                            }
                            let name = update
                                .action
                                .full_name
                                .as_deref()
                                .or(update.action.first_name.as_deref())
                                .unwrap_or("");
                            if !name.is_empty() {
                                store_ev.upsert_contact_name(&update.jid.to_string(), name);
                                if let Some(cb) = cb_ev.lock().unwrap().as_ref() {
                                    cb.on_message_update(update.jid.to_string());
                                }
                            }
                        }
                        Event::HistorySync(lazy) => {
                            let compressed = lazy.compressed_bytes().clone();
                            let store_hist = store_ev.clone();
                            let _ = tokio::task::spawn_blocking(move || {
                                let mut stream =
                                    HistorySyncStream::new(&compressed, MAX_DECOMPRESSED);
                                while let Ok(Some(conv)) = stream.next_conversation() {
                                    let jid = conv.id.clone();
                                    if jid.is_empty() || jid == "status@broadcast" {
                                        continue;
                                    }
                                    if let (Some(lid), Some(pn)) = (&conv.lid_jid, &conv.pn_jid) {
                                        store_hist.learn_lid_pair(lid, pn);
                                    }
                                    let title = conv
                                        .display_name
                                        .as_deref()
                                        .filter(|s| !s.trim().is_empty())
                                        .or_else(|| {
                                            conv.name.as_deref().filter(|s| !s.trim().is_empty())
                                        })
                                        .unwrap_or("");
                                    let last_ts = conv
                                        .last_msg_timestamp
                                        .or(conv.conversation_timestamp)
                                        .unwrap_or(0) as i64;
                                    let unread = conv.unread_count.unwrap_or(0) as i64;
                                    store_hist.upsert_chat_meta(&jid, title, last_ts, unread);
                                    if !title.is_empty() && !jid.ends_with("@g.us") {
                                        store_hist.upsert_contact_name(&jid, title);
                                    }

                                    for item in conv.messages.iter().rev().take(25).rev() {
                                        let Some(wmsg) = item.message.as_option() else {
                                            continue;
                                        };
                                        let Some(key) = wmsg.key.as_option() else {
                                            continue;
                                        };
                                        let Some(msg_id) = key.id.as_ref() else {
                                            continue;
                                        };
                                        let is_from_me = key.from_me.unwrap_or(false);
                                        let sender_jid = key
                                            .participant
                                            .clone()
                                            .or_else(|| key.remote_jid.clone())
                                            .unwrap_or_else(|| jid.clone());
                                        let sender_name = wmsg
                                            .push_name
                                            .clone()
                                            .unwrap_or_default();
                                        let ts = wmsg.message_timestamp.unwrap_or(0) as i64;
                                        let body = wmsg
                                            .message
                                            .as_option()
                                            .and_then(|m| {
                                                m.text_content().map(ToString::to_string).or_else(|| {
                                                    let b = m.get_base_message();
                                                    if b.image_message.is_set() {
                                                        Some("📷 Foto".to_string())
                                                    } else if b.video_message.is_set() {
                                                        Some("🎥 Video".to_string())
                                                    } else if b.audio_message.is_set() {
                                                        Some("🎤 Voice Note".to_string())
                                                    } else if b.sticker_message.is_set() {
                                                        Some("🎟️ Stiker".to_string())
                                                    } else if b.document_message.is_set() {
                                                        Some("📄 Dokumen".to_string())
                                                    } else {
                                                        None
                                                    }
                                                })
                                            })
                                            .unwrap_or_else(|| "💬 Pesan".to_string());
                                        let rec = ChatMessage {
                                            id: msg_id.clone(),
                                            chat_jid: jid.clone(),
                                            sender_jid,
                                            sender_name,
                                            body,
                                            timestamp: ts,
                                            is_from_me,
                                            is_deleted_by_sender: false,
                                            is_view_once: false,
                                            media_path: None,
                                        };
                                        let _ = store_hist.upsert_message(&rec);
                                    }
                                }
                                if let Ok(remainder) = stream.remainder() {
                                    for entry in &remainder.phone_number_to_lid_mappings {
                                        if let (Some(lid), Some(pn)) = (&entry.lid_jid, &entry.pn_jid) {
                                            store_hist.learn_lid_pair(lid, pn);
                                        }
                                    }
                                    for entry in &remainder.pushnames {
                                        if let (Some(id), Some(name)) = (&entry.id, &entry.pushname) {
                                            if !name.trim().is_empty() {
                                                store_hist.upsert_contact_name(id, name);
                                            }
                                        }
                                    }
                                }
                            })
                            .await;
                            if let Some(cb) = cb_ev.lock().unwrap().as_ref() {
                                cb.on_message_update(String::new());
                            }
                        }
                        _ => {}
                    }
                }
            });

            let store_msg = store.clone();
            let priv_msg = privacy_arc.clone();
            let cb_msg = cb_slot.clone();
            let dir_msg = data_dir.clone();
            let cooldown_msg = cooldown_arc.clone();
            let _ = std::fs::create_dir_all(dir_msg.join("view_once"));
            let _ = std::fs::create_dir_all(dir_msg.join("media"));

            builder = builder.on_message(move |ctx| {
                let store_msg = store_msg.clone();
                let priv_msg = priv_msg.clone();
                let cb_msg = cb_msg.clone();
                let dir_msg = dir_msg.clone();
                let cooldown_msg = cooldown_msg.clone();
                async move {
                    let cfg = priv_msg.lock().unwrap().clone();
                    let chat_jid = ctx.info.source.chat.to_string();
                    let sender_jid = ctx.info.source.sender.to_string();
                    let sender_name = ctx.info.push_name.clone();
                    let msg_id = ctx.info.id.clone();
                    let ts = ctx.info.timestamp.timestamp();
                    let is_from_me = ctx.info.source.is_from_me;

                    // 1. Handle Anti-Delete (ProtocolMessage::REVOKE)
                    if let Some(pm) = ctx.message.protocol_message.as_option() {
                        if pm.r#type == Some(ProtocolType::REVOKE) {
                            if let Some(key) = pm.key.as_option() {
                                if let Some(target_id) = key.id.as_ref() {
                                    if cfg.anti_delete {
                                        if chat_jid == "status@broadcast" {
                                            let _ = store_msg.mark_status_revoked(target_id);
                                        } else {
                                            let _ = store_msg.mark_revoked(&chat_jid, target_id);
                                        }
                                        if let Some(cb) = cb_msg.lock().unwrap().as_ref() {
                                            cb.on_message_update(chat_jid);
                                        }
                                    }
                                }
                            }
                            return;
                        }
                    }

                    // 2. Detect View-Once wrapper & media
                    let mut is_view_once = false;
                    let mut media_path: Option<String> = None;

                    let base = ctx.message.get_base_message();
                    if ctx.message.view_once_message.is_set()
                        || ctx.message.view_once_message_v2.is_set()
                        || ctx.message.view_once_message_v2_extension.is_set()
                    {
                        is_view_once = true;
                        if cfg.view_once_saver {
                            if let Some(img) = base.image_message.as_option() {
                                if let Ok(bytes) = ctx
                                    .client
                                    .download(img, DownloadLimits::default())
                                    .await
                                {
                                    let out = dir_msg.join("view_once").join(format!("{msg_id}.jpg"));
                                    if std::fs::write(&out, &bytes).is_ok() {
                                        media_path = Some(out.to_string_lossy().to_string());
                                    }
                                }
                            } else if let Some(vid) = base.video_message.as_option() {
                                if let Ok(bytes) = ctx
                                    .client
                                    .download(vid, DownloadLimits::default())
                                    .await
                                {
                                    let out = dir_msg.join("view_once").join(format!("{msg_id}.mp4"));
                                    if std::fs::write(&out, &bytes).is_ok() {
                                        media_path = Some(out.to_string_lossy().to_string());
                                    }
                                }
                            }
                        }
                    } else if let Some(img) = base.image_message.as_option() {
                        if let Ok(bytes) = ctx.client.download(img, DownloadLimits::default()).await {
                            let out = dir_msg.join("media").join(format!("{msg_id}.jpg"));
                            if std::fs::write(&out, &bytes).is_ok() {
                                media_path = Some(out.to_string_lossy().to_string());
                            }
                        }
                    }

                    let body = ctx
                        .message
                        .text_content()
                        .map(ToString::to_string)
                        .or_else(|| {
                            base.image_message
                                .as_option()
                                .and_then(|i| i.caption.clone())
                        })
                        .or_else(|| {
                            base.video_message
                                .as_option()
                                .and_then(|v| v.caption.clone())
                        })
                        .unwrap_or_else(|| {
                            if is_view_once {
                                "🔥 Media View-Once Tersimpan".to_string()
                            } else if base.image_message.is_set() {
                                "📷 Foto".to_string()
                            } else if base.video_message.is_set() {
                                "🎥 Video".to_string()
                            } else if base.audio_message.is_set() {
                                "🎤 Voice Note / Audio".to_string()
                            } else if base.sticker_message.is_set() {
                                "🎟️ Stiker".to_string()
                            } else if base.document_message.is_set() {
                                "📄 Dokumen".to_string()
                            } else {
                                "💬 Pesan".to_string()
                            }
                        });

                    if chat_jid == "status@broadcast" {
                        let st = StatusItem {
                            id: msg_id.to_string(),
                            sender_jid: sender_jid.clone(),
                            sender_name: if sender_name.is_empty() {
                                sender_jid.split('@').next().unwrap_or(&sender_jid).to_string()
                            } else {
                                sender_name.to_string()
                            },
                            body,
                            media_path,
                            timestamp: ts,
                            is_deleted: false,
                        };
                        let _ = store_msg.upsert_status(&st);
                        if let Some(cb) = cb_msg.lock().unwrap().as_ref() {
                            cb.on_message_update(chat_jid);
                        }
                        return;
                    }

                    let record = ChatMessage {
                        id: msg_id.to_string(),
                        chat_jid: chat_jid.clone(),
                        sender_jid,
                        sender_name: sender_name.to_string(),
                        body: body.clone(),
                        timestamp: ts,
                        is_from_me,
                        is_deleted_by_sender: false,
                        is_view_once,
                        media_path,
                    };

                    if let Err(e) = store_msg.upsert_message(&record) {
                        error!("Failed to store message: {e}");
                    } else {
                        if !is_from_me && !chat_jid.ends_with("@g.us") && !sender_name.trim().is_empty() {
                            store_msg.upsert_contact_name(&chat_jid, sender_name.trim());
                        }
                        if !is_from_me && !cfg.ghost_mode && cfg.read_on_reply {
                            store_msg.add_pending_read(&chat_jid, &record.id);
                        }
                        if let Some(cb) = cb_msg.lock().unwrap().as_ref() {
                            cb.on_message_update(chat_jid.clone());
                        }
                    }

                    // 3. Auto-Reply (DM only, 5 min cooldown per chat)
                    if cfg.auto_reply_enabled && !is_from_me && !chat_jid.ends_with("@g.us") {
                        let lower = body.to_lowercase();
                        let rules = store_msg.list_auto_replies();
                        if let Some(rule) = rules.into_iter().find(|r| {
                            r.enabled && (r.keyword == "*" || lower.contains(&r.keyword))
                        }) {
                            let now = std::time::SystemTime::now()
                                .duration_since(std::time::UNIX_EPOCH)
                                .map(|d| d.as_secs() as i64)
                                .unwrap_or(0);
                            let allowed = {
                                let mut map = cooldown_msg.lock().unwrap();
                                let last = map.get(&chat_jid).copied().unwrap_or(0);
                                if now - last >= 300 {
                                    map.insert(chat_jid.clone(), now);
                                    true
                                } else {
                                    false
                                }
                            };
                            if allowed {
                                if let Ok(jid) = chat_jid.parse::<Jid>() {
                                    let _ = ctx
                                        .client
                                        .send_message(jid, wa::Message::text(&rule.reply_text))
                                        .await;
                                }
                            }
                        }
                    }
                }
            });

            match builder.build().await {
                Ok(bot) => {
                    *client_slot.lock().unwrap() = Some(bot.client());
                    info!("ZapFast Core Bot running");
                    bot.run().await;
                }
                Err(e) => {
                    if let Some(cb) = cb_slot.lock().unwrap().as_ref() {
                        cb.on_error(format!("Gagal build bot: {e}"));
                    }
                }
            }
        });
    }

    pub fn send_text(&self, chat_jid: String, text: String) -> bool {
        let client_opt = self.client.lock().unwrap().clone();
        let Some(client) = client_opt else {
            return false;
        };
        let Ok(jid) = chat_jid.parse::<Jid>() else {
            return false;
        };
        let store = self.store.clone();
        let cb_slot = self.callback.clone();
        let text_clone = text.clone();
        let chat_clone = chat_jid.clone();

        self.runtime.spawn(async move {
            match client.send_message(jid.clone(), wa::Message::text(&text_clone)).await {
                Ok(sent) => {
                    let record = ChatMessage {
                        id: sent.message_id.to_string(),
                        chat_jid: chat_clone.clone(),
                        sender_jid: "me".to_string(),
                        sender_name: "Saya".to_string(),
                        body: text_clone,
                        timestamp: std::time::SystemTime::now()
                            .duration_since(std::time::UNIX_EPOCH)
                            .map(|d| d.as_secs() as i64)
                            .unwrap_or(0),
                        is_from_me: true,
                        is_deleted_by_sender: false,
                        is_view_once: false,
                        media_path: None,
                    };
                    let _ = store.upsert_message(&record);

                    // Kirim pending read receipts jika Read on Reply aktif
                    let pending = store.take_pending_reads(&chat_clone);
                    if !pending.is_empty() {
                        let refs: Vec<&str> = pending.iter().map(|s| s.as_str()).collect();
                        let _ = client.mark_as_read(&jid, None, &refs).await;
                    }

                    if let Some(cb) = cb_slot.lock().unwrap().as_ref() {
                        cb.on_message_update(chat_clone);
                    }
                }
                Err(e) => {
                    if let Some(cb) = cb_slot.lock().unwrap().as_ref() {
                        cb.on_error(format!("Gagal kirim: {e}"));
                    }
                }
            }
        });
        true
    }

    pub fn mark_chat_read(&self, chat_jid: String) {
        let _ = self.store.mark_chat_read(&chat_jid);
    }

    pub fn list_statuses(&self) -> Vec<StatusItem> {
        self.store.list_statuses()
    }

    pub fn save_quick_reply(&self, shortcut: String, reply_text: String) {
        let _ = self.store.save_quick_reply(&shortcut, &reply_text);
    }

    pub fn delete_quick_reply(&self, shortcut: String) {
        let _ = self.store.delete_quick_reply(&shortcut);
    }

    pub fn list_quick_replies(&self) -> Vec<QuickReplyItem> {
        self.store.list_quick_replies()
    }

    pub fn add_auto_reply(&self, keyword: String, reply_text: String) {
        let _ = self.store.add_auto_reply(&keyword, &reply_text);
    }

    pub fn delete_auto_reply(&self, id: i64) {
        let _ = self.store.delete_auto_reply(id);
    }

    pub fn list_auto_replies(&self) -> Vec<AutoReplyRule> {
        self.store.list_auto_replies()
    }

    pub fn set_chat_pinned(&self, chat_jid: String, pinned: bool) {
        self.store.set_chat_pinned(&chat_jid, pinned);
    }

    pub fn set_chat_archived(&self, chat_jid: String, archived: bool) {
        self.store.set_chat_archived(&chat_jid, archived);
    }

    pub fn add_scheduled_message(&self, chat_jid: String, body: String, delay_minutes: i64) {
        let now = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_secs() as i64)
            .unwrap_or(0);
        let send_at = now + (delay_minutes.max(1) * 60);
        self.store.add_scheduled_message(&chat_jid, &body, send_at);
    }

    pub fn delete_scheduled_message(&self, id: i64) {
        self.store.delete_scheduled_message(id);
    }

    pub fn list_scheduled_messages(&self) -> Vec<ScheduledMessageItem> {
        self.store.list_scheduled_messages()
    }

    pub fn send_reply(
        &self,
        chat_jid: String,
        text: String,
        quote_id: String,
        quote_sender: String,
        quote_body: String,
    ) -> bool {
        let client_opt = self.client.lock().unwrap().clone();
        let Some(client) = client_opt else {
            return false;
        };
        let Ok(jid) = chat_jid.parse::<Jid>() else {
            return false;
        };
        let store = self.store.clone();
        let cb_slot = self.callback.clone();
        self.runtime.spawn(async move {
            let mut msg = wa::Message::text(&text);
            let mut ctx = wa::ContextInfo::default();
            ctx.stanza_id = Some(quote_id);
            ctx.participant = Some(quote_sender);
            ctx.quoted_message = Some(wa::Message::text(&quote_body)).into();
            msg.set_context_info(ctx);
            if let Ok(sent) = client.send_message(jid.clone(), msg).await {
                let record = ChatMessage {
                    id: sent.message_id.to_string(),
                    chat_jid: chat_jid.clone(),
                    sender_jid: "me".to_string(),
                    sender_name: "Saya".to_string(),
                    body: format!("↩️ {quote_body}\n{text}"),
                    timestamp: std::time::SystemTime::now()
                        .duration_since(std::time::UNIX_EPOCH)
                        .map(|d| d.as_secs() as i64)
                        .unwrap_or(0),
                    is_from_me: true,
                    is_deleted_by_sender: false,
                    is_view_once: false,
                    media_path: None,
                };
                let _ = store.upsert_message(&record);
                let pending = store.take_pending_reads(&chat_jid);
                if !pending.is_empty() {
                    let refs: Vec<&str> = pending.iter().map(|s| s.as_str()).collect();
                    let _ = client.mark_as_read(&jid, None, &refs).await;
                }
                if let Some(cb) = cb_slot.lock().unwrap().as_ref() {
                    cb.on_message_update(chat_jid);
                }
            }
        });
        true
    }

    pub fn send_reaction(&self, chat_jid: String, msg_id: String, from_me: bool, emoji: String) {
        let client_opt = self.client.lock().unwrap().clone();
        let Some(client) = client_opt else {
            return;
        };
        let Ok(jid) = chat_jid.parse::<Jid>() else {
            return;
        };
        self.runtime.spawn(async move {
            let mut key = wa::MessageKey::default();
            key.remote_jid = Some(chat_jid);
            key.from_me = Some(from_me);
            key.id = Some(msg_id);
            let _ = client.send_reaction_raw(jid, key, &emoji).await;
        });
    }

    pub fn send_broadcast(&self, chat_jids: Vec<String>, text: String) {
        let client_opt = self.client.lock().unwrap().clone();
        let Some(client) = client_opt else {
            return;
        };
        let store = self.store.clone();
        let cb_slot = self.callback.clone();
        self.runtime.spawn(async move {
            for target in chat_jids {
                let Ok(jid) = target.parse::<Jid>() else {
                    continue;
                };
                if let Ok(sent) = client.send_message(jid, wa::Message::text(&text)).await {
                    let record = ChatMessage {
                        id: sent.message_id.to_string(),
                        chat_jid: target.clone(),
                        sender_jid: "me".to_string(),
                        sender_name: "Saya".to_string(),
                        body: text.clone(),
                        timestamp: std::time::SystemTime::now()
                            .duration_since(std::time::UNIX_EPOCH)
                            .map(|d| d.as_secs() as i64)
                            .unwrap_or(0),
                        is_from_me: true,
                        is_deleted_by_sender: false,
                        is_view_once: false,
                        media_path: None,
                    };
                    let _ = store.upsert_message(&record);
                    if let Some(cb) = cb_slot.lock().unwrap().as_ref() {
                        cb.on_message_update(target);
                    }
                }
                tokio::time::sleep(std::time::Duration::from_millis(1200)).await;
            }
        });
    }
}
