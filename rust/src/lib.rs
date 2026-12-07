mod db;

use db::{ChatMessage, ChatSummary, LocalStore, PrivacyConfig};
use log::{error, info};
use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use tokio::runtime::Runtime;
use wacore::proto_helpers::MessageExt;
use wacore::store::DevicePropsOverride;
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
        }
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
            builder = builder.on_connected(move |client| {
                let cb_conn = cb_conn.clone();
                let client_conn = client_conn.clone();
                async move {
                    *client_conn.lock().unwrap() = Some(client.clone());
                    if let Some(cb) = cb_conn.lock().unwrap().as_ref() {
                        cb.on_connected("Terhubung".to_string());
                    }
                }
            });

            let cb_out = cb_slot.clone();
            builder = builder.on_logged_out(move |_info| {
                let cb_out = cb_out.clone();
                async move {
                    if let Some(cb) = cb_out.lock().unwrap().as_ref() {
                        cb.on_logged_out("Sesi terputus / logout".to_string());
                    }
                }
            });

            let store_msg = store.clone();
            let priv_msg = privacy_arc.clone();
            let cb_msg = cb_slot.clone();
            let dir_msg = data_dir.clone();

            builder = builder.on_message(move |ctx| {
                let store_msg = store_msg.clone();
                let priv_msg = priv_msg.clone();
                let cb_msg = cb_msg.clone();
                let dir_msg = dir_msg.clone();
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
                                        let _ = store_msg.mark_revoked(&chat_jid, target_id);
                                        if let Some(cb) = cb_msg.lock().unwrap().as_ref() {
                                            cb.on_message_update(chat_jid);
                                        }
                                    }
                                }
                            }
                            return;
                        }
                    }

                    // 2. Detect View-Once wrapper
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
                                "[Media View-Once Tersimpan]".to_string()
                            } else {
                                "[Media / Pesan]".to_string()
                            }
                        });

                    let record = ChatMessage {
                        id: msg_id.to_string(),
                        chat_jid: chat_jid.clone(),
                        sender_jid,
                        sender_name: sender_name.to_string(),
                        body,
                        timestamp: ts,
                        is_from_me,
                        is_deleted_by_sender: false,
                        is_view_once,
                        media_path,
                    };

                    if let Err(e) = store_msg.upsert_message(&record) {
                        error!("Failed to store message: {e}");
                    } else if let Some(cb) = cb_msg.lock().unwrap().as_ref() {
                        cb.on_message_update(chat_jid);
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
            match client.send_message(jid, wa::Message::text(&text_clone)).await {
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
}
