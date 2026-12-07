use rusqlite::{Connection, params};
use std::path::Path;
use std::sync::Mutex;

#[derive(Clone, Debug, uniffi::Record)]
pub struct PrivacyConfig {
    pub ghost_mode: bool,
    pub anti_delete: bool,
    pub view_once_saver: bool,
    pub android_pairing_mode: bool,
    pub freeze_last_seen: bool,
}

impl Default for PrivacyConfig {
    fn default() -> Self {
        Self {
            ghost_mode: true,
            anti_delete: true,
            view_once_saver: true,
            android_pairing_mode: true,
            freeze_last_seen: true,
        }
    }
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct ChatSummary {
    pub jid: String,
    pub title: String,
    pub last_message: String,
    pub last_timestamp: i64,
    pub unread_count: i64,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct ChatMessage {
    pub id: String,
    pub chat_jid: String,
    pub sender_jid: String,
    pub sender_name: String,
    pub body: String,
    pub timestamp: i64,
    pub is_from_me: bool,
    pub is_deleted_by_sender: bool,
    pub is_view_once: bool,
    pub media_path: Option<String>,
}

pub struct LocalStore {
    conn: Mutex<Connection>,
}

impl LocalStore {
    pub fn open(db_path: &Path) -> anyhow::Result<Self> {
        let conn = Connection::open(db_path)?;
        conn.execute_batch(
            "
            PRAGMA journal_mode=WAL;
            CREATE TABLE IF NOT EXISTS settings (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            );
            CREATE TABLE IF NOT EXISTS chats (
                jid TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                last_message TEXT NOT NULL DEFAULT '',
                last_timestamp INTEGER NOT NULL DEFAULT 0,
                unread_count INTEGER NOT NULL DEFAULT 0
            );
            CREATE TABLE IF NOT EXISTS messages (
                id TEXT NOT NULL,
                chat_jid TEXT NOT NULL,
                sender_jid TEXT NOT NULL,
                sender_name TEXT NOT NULL,
                body TEXT NOT NULL,
                timestamp INTEGER NOT NULL,
                is_from_me INTEGER NOT NULL DEFAULT 0,
                is_deleted_by_sender INTEGER NOT NULL DEFAULT 0,
                is_view_once INTEGER NOT NULL DEFAULT 0,
                media_path TEXT,
                PRIMARY KEY (chat_jid, id)
            );
            CREATE INDEX IF NOT EXISTS idx_messages_chat_ts ON messages(chat_jid, timestamp);
            ",
        )?;
        Ok(Self {
            conn: Mutex::new(conn),
        })
    }

    pub fn load_privacy(&self) -> PrivacyConfig {
        let conn = self.conn.lock().unwrap();
        let get_bool = |k: &str, def: bool| -> bool {
            conn.query_row("SELECT value FROM settings WHERE key = ?1", [k], |r| {
                r.get::<_, String>(0)
            })
            .ok()
            .map(|v| v == "1" || v == "true")
            .unwrap_or(def)
        };
        PrivacyConfig {
            ghost_mode: get_bool("ghost_mode", true),
            anti_delete: get_bool("anti_delete", true),
            view_once_saver: get_bool("view_once_saver", true),
            android_pairing_mode: get_bool("android_pairing_mode", true),
            freeze_last_seen: get_bool("freeze_last_seen", true),
        }
    }

    pub fn save_privacy(&self, cfg: &PrivacyConfig) -> anyhow::Result<()> {
        let conn = self.conn.lock().unwrap();
        let pairs = [
            ("ghost_mode", cfg.ghost_mode),
            ("anti_delete", cfg.anti_delete),
            ("view_once_saver", cfg.view_once_saver),
            ("android_pairing_mode", cfg.android_pairing_mode),
            ("freeze_last_seen", cfg.freeze_last_seen),
        ];
        for (k, v) in pairs {
            conn.execute(
                "INSERT INTO settings (key, value) VALUES (?1, ?2)
                 ON CONFLICT(key) DO UPDATE SET value = excluded.value",
                params![k, if v { "1" } else { "0" }],
            )?;
        }
        Ok(())
    }

    pub fn upsert_message(&self, msg: &ChatMessage) -> anyhow::Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            "INSERT INTO messages (
                id, chat_jid, sender_jid, sender_name, body, timestamp,
                is_from_me, is_deleted_by_sender, is_view_once, media_path
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10)
             ON CONFLICT(chat_jid, id) DO UPDATE SET
                body = excluded.body,
                media_path = COALESCE(excluded.media_path, messages.media_path)",
            params![
                msg.id,
                msg.chat_jid,
                msg.sender_jid,
                msg.sender_name,
                msg.body,
                msg.timestamp,
                if msg.is_from_me { 1 } else { 0 },
                if msg.is_deleted_by_sender { 1 } else { 0 },
                if msg.is_view_once { 1 } else { 0 },
                msg.media_path,
            ],
        )?;

        let title = if msg.sender_name.is_empty() {
            msg.chat_jid.clone()
        } else if msg.is_from_me {
            msg.chat_jid.clone()
        } else {
            msg.sender_name.clone()
        };

        conn.execute(
            "INSERT INTO chats (jid, title, last_message, last_timestamp, unread_count)
             VALUES (?1, ?2, ?3, ?4, ?5)
             ON CONFLICT(jid) DO UPDATE SET
                last_message = excluded.last_message,
                last_timestamp = MAX(chats.last_timestamp, excluded.last_timestamp),
                unread_count = CASE WHEN ?6 = 1 THEN chats.unread_count ELSE chats.unread_count + 1 END",
            params![
                msg.chat_jid,
                title,
                msg.body,
                msg.timestamp,
                if msg.is_from_me { 0 } else { 1 },
                if msg.is_from_me { 1 } else { 0 },
            ],
        )?;
        Ok(())
    }

    pub fn mark_revoked(&self, chat_jid: &str, msg_id: &str) -> anyhow::Result<bool> {
        let conn = self.conn.lock().unwrap();
        let changed = conn.execute(
            "UPDATE messages SET is_deleted_by_sender = 1 WHERE chat_jid = ?1 AND id = ?2",
            params![chat_jid, msg_id],
        )?;
        Ok(changed > 0)
    }

    pub fn list_chats(&self) -> Vec<ChatSummary> {
        let conn = self.conn.lock().unwrap();
        let Ok(mut stmt) = conn.prepare(
            "SELECT jid, title, last_message, last_timestamp, unread_count
             FROM chats ORDER BY last_timestamp DESC LIMIT 200",
        ) else {
            return Vec::new();
        };
        let rows = stmt
            .query_map([], |r| {
                Ok(ChatSummary {
                    jid: r.get(0)?,
                    title: r.get(1)?,
                    last_message: r.get(2)?,
                    last_timestamp: r.get(3)?,
                    unread_count: r.get(4)?,
                })
            })
            .ok();
        rows.map(|it| it.filter_map(Result::ok).collect())
            .unwrap_or_default()
    }

    pub fn list_messages(&self, chat_jid: &str) -> Vec<ChatMessage> {
        let conn = self.conn.lock().unwrap();
        let _ = conn.execute(
            "UPDATE chats SET unread_count = 0 WHERE jid = ?1",
            params![chat_jid],
        );
        let Ok(mut stmt) = conn.prepare(
            "SELECT id, chat_jid, sender_jid, sender_name, body, timestamp,
                    is_from_me, is_deleted_by_sender, is_view_once, media_path
             FROM messages WHERE chat_jid = ?1 ORDER BY timestamp ASC LIMIT 500",
        ) else {
            return Vec::new();
        };
        let rows = stmt
            .query_map([chat_jid], |r| {
                Ok(ChatMessage {
                    id: r.get(0)?,
                    chat_jid: r.get(1)?,
                    sender_jid: r.get(2)?,
                    sender_name: r.get(3)?,
                    body: r.get(4)?,
                    timestamp: r.get(5)?,
                    is_from_me: r.get::<_, i64>(6)? != 0,
                    is_deleted_by_sender: r.get::<_, i64>(7)? != 0,
                    is_view_once: r.get::<_, i64>(8)? != 0,
                    media_path: r.get(9)?,
                })
            })
            .ok();
        rows.map(|it| it.filter_map(Result::ok).collect())
            .unwrap_or_default()
    }
}
