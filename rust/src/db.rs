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
    pub auto_reply_enabled: bool,
}

impl Default for PrivacyConfig {
    fn default() -> Self {
        Self {
            ghost_mode: true,
            anti_delete: true,
            view_once_saver: true,
            android_pairing_mode: true,
            freeze_last_seen: true,
            auto_reply_enabled: false,
        }
    }
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct QuickReplyItem {
    pub shortcut: String,
    pub reply_text: String,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct AutoReplyRule {
    pub id: i64,
    pub keyword: String,
    pub reply_text: String,
    pub enabled: bool,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct StatusItem {
    pub id: String,
    pub sender_jid: String,
    pub sender_name: String,
    pub body: String,
    pub media_path: Option<String>,
    pub timestamp: i64,
    pub is_deleted: bool,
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
            CREATE TABLE IF NOT EXISTS quick_replies (
                shortcut TEXT PRIMARY KEY,
                reply_text TEXT NOT NULL
            );
            CREATE TABLE IF NOT EXISTS auto_reply_rules (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                keyword TEXT NOT NULL,
                reply_text TEXT NOT NULL,
                enabled INTEGER NOT NULL DEFAULT 1
            );
            CREATE TABLE IF NOT EXISTS status_updates (
                id TEXT PRIMARY KEY,
                sender_jid TEXT NOT NULL,
                sender_name TEXT NOT NULL,
                body TEXT NOT NULL,
                media_path TEXT,
                timestamp INTEGER NOT NULL,
                is_deleted INTEGER NOT NULL DEFAULT 0
            );
            CREATE TABLE IF NOT EXISTS contacts (
                jid TEXT PRIMARY KEY,
                name TEXT NOT NULL
            );
            CREATE TABLE IF NOT EXISTS lid_map (
                lid TEXT PRIMARY KEY,
                pn TEXT NOT NULL
            );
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
            auto_reply_enabled: get_bool("auto_reply_enabled", false),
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
            ("auto_reply_enabled", cfg.auto_reply_enabled),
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

        let formatted_jid = msg
            .chat_jid
            .split('@')
            .next()
            .unwrap_or(&msg.chat_jid)
            .to_string();
        let is_group = msg.chat_jid.ends_with("@g.us");
        let clean_name = msg.sender_name.trim();

        // Check saved contact name or lid_map before falling back
        let saved_contact: Option<String> = conn
            .query_row(
                "SELECT name FROM contacts WHERE jid = ?1 OR jid = (SELECT pn FROM lid_map WHERE lid = ?1)",
                params![msg.chat_jid],
                |r| r.get(0),
            )
            .ok();

        let incoming_title = if let Some(c) = saved_contact.filter(|s| !s.trim().is_empty()) {
            c
        } else if !msg.is_from_me && !is_group && !clean_name.is_empty() {
            clean_name.to_string()
        } else {
            formatted_jid.clone()
        };

        conn.execute(
            "INSERT INTO chats (jid, title, last_message, last_timestamp, unread_count)
             VALUES (?1, ?2, ?3, ?4, ?5)
             ON CONFLICT(jid) DO UPDATE SET
                title = CASE
                    WHEN ?7 = 1 AND chats.title = ?8 THEN excluded.title
                    WHEN ?7 = 1 AND chats.title LIKE '%@%' THEN excluded.title
                    ELSE chats.title
                END,
                last_message = excluded.last_message,
                last_timestamp = MAX(chats.last_timestamp, excluded.last_timestamp),
                unread_count = CASE WHEN ?6 = 1 THEN chats.unread_count ELSE chats.unread_count + 1 END",
            params![
                msg.chat_jid,
                incoming_title,
                msg.body,
                msg.timestamp,
                if msg.is_from_me { 0 } else { 1 },
                if msg.is_from_me { 1 } else { 0 },
                if !msg.is_from_me && !is_group && !clean_name.is_empty() { 1 } else { 0 },
                formatted_jid,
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

    pub fn upsert_status(&self, st: &StatusItem) -> anyhow::Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            "INSERT INTO status_updates (id, sender_jid, sender_name, body, media_path, timestamp, is_deleted)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)
             ON CONFLICT(id) DO UPDATE SET
                body = excluded.body,
                media_path = COALESCE(excluded.media_path, status_updates.media_path)",
            params![
                st.id,
                st.sender_jid,
                st.sender_name,
                st.body,
                st.media_path,
                st.timestamp,
                if st.is_deleted { 1 } else { 0 }
            ],
        )?;
        Ok(())
    }

    pub fn mark_status_revoked(&self, id: &str) -> anyhow::Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            "UPDATE status_updates SET is_deleted = 1 WHERE id = ?1",
            params![id],
        )?;
        Ok(())
    }

    pub fn list_statuses(&self) -> Vec<StatusItem> {
        let conn = self.conn.lock().unwrap();
        let Ok(mut stmt) = conn.prepare(
            "SELECT id, sender_jid, sender_name, body, media_path, timestamp, is_deleted
             FROM status_updates ORDER BY timestamp DESC LIMIT 100",
        ) else {
            return Vec::new();
        };
        let rows = stmt
            .query_map([], |r| {
                Ok(StatusItem {
                    id: r.get(0)?,
                    sender_jid: r.get(1)?,
                    sender_name: r.get(2)?,
                    body: r.get(3)?,
                    media_path: r.get(4)?,
                    timestamp: r.get(5)?,
                    is_deleted: r.get::<_, i64>(6)? != 0,
                })
            })
            .ok();
        rows.map(|it| it.filter_map(Result::ok).collect())
            .unwrap_or_default()
    }

    pub fn save_quick_reply(&self, shortcut: &str, reply_text: &str) -> anyhow::Result<()> {
        let conn = self.conn.lock().unwrap();
        let clean = shortcut.trim().trim_start_matches('/').to_lowercase();
        conn.execute(
            "INSERT INTO quick_replies (shortcut, reply_text) VALUES (?1, ?2)
             ON CONFLICT(shortcut) DO UPDATE SET reply_text = excluded.reply_text",
            params![clean, reply_text],
        )?;
        Ok(())
    }

    pub fn delete_quick_reply(&self, shortcut: &str) -> anyhow::Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute("DELETE FROM quick_replies WHERE shortcut = ?1", params![shortcut])?;
        Ok(())
    }

    pub fn list_quick_replies(&self) -> Vec<QuickReplyItem> {
        let conn = self.conn.lock().unwrap();
        let Ok(mut stmt) = conn.prepare("SELECT shortcut, reply_text FROM quick_replies ORDER BY shortcut ASC") else {
            return Vec::new();
        };
        let rows = stmt
            .query_map([], |r| {
                Ok(QuickReplyItem {
                    shortcut: r.get(0)?,
                    reply_text: r.get(1)?,
                })
            })
            .ok();
        rows.map(|it| it.filter_map(Result::ok).collect())
            .unwrap_or_default()
    }

    pub fn add_auto_reply(&self, keyword: &str, reply_text: &str) -> anyhow::Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            "INSERT INTO auto_reply_rules (keyword, reply_text, enabled) VALUES (?1, ?2, 1)",
            params![keyword.trim().to_lowercase(), reply_text],
        )?;
        Ok(())
    }

    pub fn delete_auto_reply(&self, id: i64) -> anyhow::Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute("DELETE FROM auto_reply_rules WHERE id = ?1", params![id])?;
        Ok(())
    }

    pub fn list_auto_replies(&self) -> Vec<AutoReplyRule> {
        let conn = self.conn.lock().unwrap();
        let Ok(mut stmt) = conn.prepare("SELECT id, keyword, reply_text, enabled FROM auto_reply_rules ORDER BY id DESC") else {
            return Vec::new();
        };
        let rows = stmt
            .query_map([], |r| {
                Ok(AutoReplyRule {
                    id: r.get(0)?,
                    keyword: r.get(1)?,
                    reply_text: r.get(2)?,
                    enabled: r.get::<_, i64>(3)? != 0,
                })
            })
            .ok();
        rows.map(|it| it.filter_map(Result::ok).collect())
            .unwrap_or_default()
    }

    pub fn learn_lid_pair(&self, lid: &str, pn: &str) {
        let conn = self.conn.lock().unwrap();
        let _ = conn.execute(
            "INSERT INTO lid_map (lid, pn) VALUES (?1, ?2) ON CONFLICT(lid) DO UPDATE SET pn = excluded.pn",
            params![lid, pn],
        );
        // Update chat title if contact name exists for pn
        let _ = conn.execute(
            "UPDATE chats SET title = COALESCE((SELECT name FROM contacts WHERE jid = ?2), chats.title) WHERE jid = ?1",
            params![lid, pn],
        );
    }

    pub fn upsert_contact_name(&self, jid: &str, name: &str) {
        let clean = name.trim();
        if clean.is_empty() {
            return;
        }
        let conn = self.conn.lock().unwrap();
        let _ = conn.execute(
            "INSERT INTO contacts (jid, name) VALUES (?1, ?2) ON CONFLICT(jid) DO UPDATE SET name = excluded.name",
            params![jid, clean],
        );
        let _ = conn.execute(
            "UPDATE chats SET title = ?2 WHERE jid = ?1 OR jid IN (SELECT lid FROM lid_map WHERE pn = ?1)",
            params![jid, clean],
        );
    }

    pub fn upsert_chat_meta(&self, jid: &str, title: &str, last_ts: i64, unread: i64) {
        let conn = self.conn.lock().unwrap();
        let clean_title = title.trim();
        let fallback = jid.split('@').next().unwrap_or(jid);
        let final_title = if clean_title.is_empty() { fallback } else { clean_title };
        let _ = conn.execute(
            "INSERT INTO chats (jid, title, last_message, last_timestamp, unread_count)
             VALUES (?1, ?2, '', ?3, ?4)
             ON CONFLICT(jid) DO UPDATE SET
                title = CASE WHEN ?5 = 1 THEN excluded.title ELSE chats.title END,
                last_timestamp = MAX(chats.last_timestamp, excluded.last_timestamp)",
            params![jid, final_title, last_ts, unread, if clean_title.is_empty() { 0 } else { 1 }],
        );
    }

    pub fn mark_chat_read(&self, chat_jid: &str) -> anyhow::Result<()> {
        let conn = self.conn.lock().unwrap();
        conn.execute(
            "UPDATE chats SET unread_count = 0 WHERE jid = ?1",
            params![chat_jid],
        )?;
        Ok(())
    }
}
