package com.zapfast.android.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import uniffi.zapfast_core.AutoReplyRule
import uniffi.zapfast_core.ChatMessage
import uniffi.zapfast_core.ChatSummary
import uniffi.zapfast_core.EngineCallback
import uniffi.zapfast_core.PrivacyConfig
import uniffi.zapfast_core.QuickReplyItem
import uniffi.zapfast_core.ScheduledMessageItem
import uniffi.zapfast_core.StatusItem
import uniffi.zapfast_core.ZapFastEngine
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object EngineHolder : EngineCallback {
    private var engine: ZapFastEngine? = null
    private val ioScope = CoroutineScope(Dispatchers.IO)

    private val _qrCode = MutableStateFlow<String?>(null)
    val qrCode: StateFlow<String?> = _qrCode

    private val _pairingCode = MutableStateFlow<String?>(null)
    val pairingCode: StateFlow<String?> = _pairingCode

    private val _connectionState = MutableStateFlow("Belum Terhubung")
    val connectionState: StateFlow<String> = _connectionState

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected

    private val _hasSession = MutableStateFlow(false)
    val hasSession: StateFlow<Boolean> = _hasSession

    private val _chats = MutableStateFlow<List<ChatSummary>>(emptyList())
    val chats: StateFlow<List<ChatSummary>> = _chats

    private val _statuses = MutableStateFlow<List<StatusItem>>(emptyList())
    val statuses: StateFlow<List<StatusItem>> = _statuses

    private val _scheduledMessages = MutableStateFlow<List<ScheduledMessageItem>>(emptyList())
    val scheduledMessages: StateFlow<List<ScheduledMessageItem>> = _scheduledMessages

    private val _quickReplies = MutableStateFlow<List<QuickReplyItem>>(emptyList())
    val quickReplies: StateFlow<List<QuickReplyItem>> = _quickReplies

    private val _autoReplies = MutableStateFlow<List<AutoReplyRule>>(emptyList())
    val autoReplies: StateFlow<List<AutoReplyRule>> = _autoReplies

    private val _activeChatJid = MutableStateFlow<String?>(null)
    val activeChatJid: StateFlow<String?> = _activeChatJid

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages

    private val _privacy = MutableStateFlow(
        PrivacyConfig(
            ghostMode = true,
            antiDelete = true,
            viewOnceSaver = true,
            androidPairingMode = true,
            freezeLastSeen = true,
            autoReplyEnabled = false,
            readOnReply = false,
            dndMode = false,
            screenBlur = false
        )
    )
    val privacy: StateFlow<PrivacyConfig> = _privacy

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError

    fun init(context: Context) {
        if (engine != null) return
        val dir = context.filesDir.resolve("zapfast_data").apply { mkdirs() }
        val instance = ZapFastEngine(dir.absolutePath)
        instance.setCallback(this)
        engine = instance
        _privacy.value = instance.getPrivacy()
        _chats.value = instance.getChats()
        _statuses.value = instance.listStatuses()
        _quickReplies.value = instance.listQuickReplies()
        _autoReplies.value = instance.listAutoReplies()
        val saved = instance.hasSavedSession()
        _hasSession.value = saved
        if (saved && !_isConnected.value) {
            startSession(null)
        }
    }

    fun startSession(phoneNumber: String?) {
        _lastError.value = null
        _connectionState.value = "Menghubungkan..."
        engine?.startSession(phoneNumber?.takeIf { it.isNotBlank() })
    }

    fun logout() {
        engine?.logout()
        _isConnected.value = false
        _hasSession.value = false
        _qrCode.value = null
        _pairingCode.value = null
        _connectionState.value = "Sesi dihapus"
    }

    fun openChat(jid: String?) {
        _activeChatJid.value = jid
        if (jid != null) {
            engine?.markChatRead(jid)
            _chats.value = engine?.getChats().orEmpty()
            _messages.value = engine?.getMessages(jid).orEmpty()
        } else {
            _messages.value = emptyList()
        }
    }

    fun sendText(jid: String, text: String) {
        if (text.isBlank()) return
        engine?.sendText(jid, text.trim())
    }

    fun updatePrivacy(config: PrivacyConfig) {
        _privacy.value = config
        engine?.updatePrivacy(config)
    }

    fun saveQuickReply(shortcut: String, replyText: String) {
        if (shortcut.isBlank() || replyText.isBlank()) return
        engine?.saveQuickReply(shortcut, replyText)
        _quickReplies.value = engine?.listQuickReplies().orEmpty()
    }

    fun deleteQuickReply(shortcut: String) {
        engine?.deleteQuickReply(shortcut)
        _quickReplies.value = engine?.listQuickReplies().orEmpty()
    }

    fun addAutoReply(keyword: String, replyText: String) {
        if (keyword.isBlank() || replyText.isBlank()) return
        engine?.addAutoReply(keyword, replyText)
        _autoReplies.value = engine?.listAutoReplies().orEmpty()
    }

    fun deleteAutoReply(id: Long) {
        engine?.deleteAutoReply(id)
        _autoReplies.value = engine?.listAutoReplies().orEmpty()
    }

    fun translateText(text: String, targetLang: String = "id", onResult: (String) -> Unit) {
        ioScope.launch {
            val result = try {
                val q = URLEncoder.encode(text, "UTF-8")
                val url = URL("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$targetLang&dt=t&q=$q")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 6000
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONArray(body)
                val segments = root.getJSONArray(0)
                buildString {
                    for (i in 0 until segments.length()) {
                        append(segments.getJSONArray(i).getString(0))
                    }
                }
            } catch (e: Exception) {
                "Gagal terjemahkan: ${e.message}"
            }
            withContext(Dispatchers.Main) { onResult(result) }
        }
    }

    fun setChatPinned(chatJid: String, pinned: Boolean) {
        engine?.setChatPinned(chatJid, pinned)
        _chats.value = engine?.getChats().orEmpty()
    }

    fun setChatArchived(chatJid: String, archived: Boolean) {
        engine?.setChatArchived(chatJid, archived)
        _chats.value = engine?.getChats().orEmpty()
    }

    fun refreshScheduledMessages() {
        _scheduledMessages.value = engine?.listScheduledMessages().orEmpty()
    }

    fun addScheduledMessage(chatJid: String, body: String, delayMinutes: Long) {
        engine?.addScheduledMessage(chatJid, body, delayMinutes)
        refreshScheduledMessages()
    }

    fun deleteScheduledMessage(id: Long) {
        engine?.deleteScheduledMessage(id)
        refreshScheduledMessages()
    }

    fun sendReply(chatJid: String, text: String, quoteId: String, quoteSender: String, quoteBody: String) {
        engine?.sendReply(chatJid, text, quoteId, quoteSender, quoteBody)
    }

    fun sendReaction(chatJid: String, msgId: String, fromMe: Boolean, emoji: String) {
        engine?.sendReaction(chatJid, msgId, fromMe, emoji)
    }

    fun sendBroadcast(chatJids: List<String>, text: String) {
        engine?.sendBroadcast(chatJids, text)
    }

    override fun onQrCode(qr: String) {
        _qrCode.value = qr
        _connectionState.value = "Scan QR Code dari WhatsApp HP"
    }

    override fun onPairingCode(code: String) {
        _pairingCode.value = code
        _connectionState.value = "Masukkan Kode Pairing di WhatsApp"
    }

    override fun onConnected(phoneJid: String) {
        _isConnected.value = true
        _hasSession.value = true
        _qrCode.value = null
        _pairingCode.value = null
        _connectionState.value = "Terhubung"
        _chats.value = engine?.getChats().orEmpty()
        _statuses.value = engine?.listStatuses().orEmpty()
    }

    override fun onLoggedOut(reason: String) {
        _isConnected.value = false
        _hasSession.value = false
        _qrCode.value = null
        _pairingCode.value = null
        _connectionState.value = reason
    }

    override fun onMessageUpdate(chatJid: String) {
        _chats.value = engine?.getChats().orEmpty()
        if (chatJid == "status@broadcast") {
            _statuses.value = engine?.listStatuses().orEmpty()
        }
        if (_activeChatJid.value == chatJid) {
            engine?.markChatRead(chatJid)
            _messages.value = engine?.getMessages(chatJid).orEmpty()
        }
    }

    override fun onError(message: String) {
        _lastError.value = message
        _connectionState.value = "Error: $message"
    }
}
