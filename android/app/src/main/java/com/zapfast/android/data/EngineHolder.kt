package com.zapfast.android.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import uniffi.zapfast_core.ChatMessage
import uniffi.zapfast_core.ChatSummary
import uniffi.zapfast_core.EngineCallback
import uniffi.zapfast_core.PrivacyConfig
import uniffi.zapfast_core.ZapFastEngine

object EngineHolder : EngineCallback {
    private var engine: ZapFastEngine? = null

    private val _qrCode = MutableStateFlow<String?>(null)
    val qrCode: StateFlow<String?> = _qrCode

    private val _pairingCode = MutableStateFlow<String?>(null)
    val pairingCode: StateFlow<String?> = _pairingCode

    private val _connectionState = MutableStateFlow("Belum Terhubung")
    val connectionState: StateFlow<String> = _connectionState

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected

    private val _chats = MutableStateFlow<List<ChatSummary>>(emptyList())
    val chats: StateFlow<List<ChatSummary>> = _chats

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
            freezeLastSeen = true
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
    }

    fun startSession(phoneNumber: String?) {
        _lastError.value = null
        _connectionState.value = "Menghubungkan..."
        engine?.startSession(phoneNumber?.takeIf { it.isNotBlank() })
    }

    fun openChat(jid: String?) {
        _activeChatJid.value = jid
        _messages.value = if (jid != null) engine?.getMessages(jid).orEmpty() else emptyList()
    }

    fun sendText(jid: String, text: String) {
        if (text.isBlank()) return
        engine?.sendText(jid, text.trim())
    }

    fun updatePrivacy(config: PrivacyConfig) {
        _privacy.value = config
        engine?.updatePrivacy(config)
    }

    override fun onQrCode(qr: String) {
        _qrCode.value = qr
        _connectionState.value = "Scan QR Code dari HP utama"
    }

    override fun onPairingCode(code: String) {
        _pairingCode.value = code
        _connectionState.value = "Masukkan Kode Pairing di WA"
    }

    override fun onConnected(phoneJid: String) {
        _isConnected.value = true
        _qrCode.value = null
        _pairingCode.value = null
        _connectionState.value = "Terhubung"
        _chats.value = engine?.getChats().orEmpty()
    }

    override fun onLoggedOut(reason: String) {
        _isConnected.value = false
        _connectionState.value = reason
    }

    override fun onMessageUpdate(chatJid: String) {
        _chats.value = engine?.getChats().orEmpty()
        if (_activeChatJid.value == chatJid) {
            _messages.value = engine?.getMessages(chatJid).orEmpty()
        }
    }

    override fun onError(message: String) {
        _lastError.value = message
        _connectionState.value = "Error: $message"
    }
}
