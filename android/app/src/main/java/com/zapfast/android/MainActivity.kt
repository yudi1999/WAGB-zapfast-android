package com.zapfast.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.zapfast.android.data.EngineHolder
import com.zapfast.android.data.PinLockManager
import com.zapfast.android.service.ZapFastService
import uniffi.zapfast_core.ChatMessage
import uniffi.zapfast_core.ChatSummary
import uniffi.zapfast_core.PrivacyConfig

private val AmoledBlack = Color(0xFF000000)
private val AmoledSurface = Color(0xFF111114)
private val CrimsonAccent = Color(0xFFDC143C)
private val TextPrimary = Color(0xFFF3F4F6)
private val TextMuted = Color(0xFF9CA3AF)

class MainActivity : ComponentActivity() {
    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        EngineHolder.init(applicationContext)
        val svcIntent = Intent(this, ZapFastService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(svcIntent)
        } else {
            startService(svcIntent)
        }

        val pinManager = PinLockManager(applicationContext)

        setContent {
            val colors = darkColorScheme(
                primary = CrimsonAccent,
                background = AmoledBlack,
                surface = AmoledSurface,
                onPrimary = Color.White,
                onBackground = TextPrimary,
                onSurface = TextPrimary
            )
            MaterialTheme(colorScheme = colors) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = AmoledBlack
                ) {
                    ZapFastApp(pinManager)
                }
            }
        }
    }
}

@Composable
private fun ZapFastApp(pinManager: PinLockManager) {
    var unlocked by remember { mutableStateOf(!pinManager.hasPin()) }
    var showSettings by remember { mutableStateOf(false) }

    val isConnected by EngineHolder.isConnected.collectAsState()
    val activeChatJid by EngineHolder.activeChatJid.collectAsState()

    if (!unlocked) {
        PinLockScreen(
            onUnlock = { pin ->
                if (pinManager.verifyPin(pin)) {
                    unlocked = true
                    true
                } else {
                    false
                }
            }
        )
        return
    }

    if (showSettings) {
        PrivacySettingsScreen(
            pinManager = pinManager,
            onBack = { showSettings = false }
        )
        return
    }

    if (activeChatJid != null) {
        ChatRoomScreen(
            chatJid = activeChatJid!!,
            onBack = { EngineHolder.openChat(null) }
        )
        return
    }

    if (!isConnected) {
        PairingScreen(onOpenSettings = { showSettings = true })
    } else {
        ChatListScreen(onOpenSettings = { showSettings = true })
    }
}

@Composable
private fun PinLockScreen(onUnlock: (String) -> Boolean) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Default.Lock,
            contentDescription = null,
            tint = CrimsonAccent,
            modifier = Modifier.size(56.dp)
        )
        Spacer(Modifier.height(16.dp))
        Text("ZapFast Plus", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
        Text("Masukkan PIN Keamanan", fontSize = 14.sp, color = TextMuted)
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            value = pin,
            onValueChange = {
                pin = it
                error = false
            },
            label = { Text("PIN") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            isError = error
        )
        if (error) {
            Spacer(Modifier.height(8.dp))
            Text("PIN salah", color = CrimsonAccent, fontSize = 12.sp)
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                if (!onUnlock(pin)) {
                    error = true
                    pin = ""
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = CrimsonAccent)
        ) {
            Text("Buka Aplikasi")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PairingScreen(onOpenSettings: () -> Unit) {
    val qrData by EngineHolder.qrCode.collectAsState()
    val pairingCode by EngineHolder.pairingCode.collectAsState()
    val status by EngineHolder.connectionState.collectAsState()
    val error by EngineHolder.lastError.collectAsState()
    var phoneInput by remember { mutableStateOf("") }

    Scaffold(
        containerColor = AmoledBlack,
        topBar = {
            TopAppBar(
                title = { Text("ZapFast Plus", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AmoledBlack),
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings", tint = CrimsonAccent)
                    }
                }
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Status: $status", color = TextMuted, fontSize = 13.sp)
            if (error != null) {
                Text(error!!, color = CrimsonAccent, fontSize = 12.sp)
            }

            if (qrData != null) {
                val bmp = remember(qrData) { generateQrBitmap(qrData!!) }
                if (bmp != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .padding(12.dp)
                    ) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "QR Code",
                            modifier = Modifier.size(230.dp)
                        )
                    }
                }
            }

            if (pairingCode != null) {
                Card(colors = CardDefaults.cardColors(containerColor = AmoledSurface)) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("Kode Pairing", color = TextMuted, fontSize = 12.sp)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            pairingCode!!,
                            color = CrimsonAccent,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 4.sp
                        )
                    }
                }
            }

            OutlinedTextField(
                value = phoneInput,
                onValueChange = { phoneInput = it },
                label = { Text("Nomor HP (opsional, misal 62812xxx)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = { EngineHolder.startSession(null) },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonAccent),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Scan QR")
                }
                OutlinedButton(
                    onClick = { EngineHolder.startSession(phoneInput) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Kode Pairing")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatListScreen(onOpenSettings: () -> Unit) {
    val chats by EngineHolder.chats.collectAsState()
    val privacy by EngineHolder.privacy.collectAsState()

    Scaffold(
        containerColor = AmoledBlack,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("ZapFast Plus", fontWeight = FontWeight.Bold)
                        if (privacy.ghostMode) {
                            Text("Ghost Mode Aktif", fontSize = 11.sp, color = CrimsonAccent)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AmoledBlack),
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Shield, contentDescription = "GB Privacy", tint = CrimsonAccent)
                    }
                }
            )
        }
    ) { pad ->
        if (chats.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(pad),
                contentAlignment = Alignment.Center
            ) {
                Text("Menunggu pesan masuk...", color = TextMuted)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(pad)) {
                items(chats, key = { it.jid }) { chat ->
                    ChatRow(chat) { EngineHolder.openChat(chat.jid) }
                    HorizontalDivider(color = Color(0xFF1F1F24))
                }
            }
        }
    }
}

@Composable
private fun ChatRow(chat: ChatSummary, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Text(
            text = chat.title.ifBlank { chat.jid },
            color = TextPrimary,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = chat.lastMessage,
            color = TextMuted,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatRoomScreen(chatJid: String, onBack: () -> Unit) {
    val messages by EngineHolder.messages.collectAsState()
    var input by remember { mutableStateOf("") }

    Scaffold(
        containerColor = AmoledBlack,
        topBar = {
            TopAppBar(
                title = { Text(chatJid.substringBefore("@"), maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AmoledBlack)
            )
        }
    ) { pad ->
        Column(modifier = Modifier.fillMaxSize().padding(pad)) {
            LazyColumn(
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    MessageBubble(msg)
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AmoledSurface)
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Ketik pesan...") },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                IconButton(onClick = {
                    EngineHolder.sendText(chatJid, input)
                    input = ""
                }) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Kirim", tint = CrimsonAccent)
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(msg: ChatMessage) {
    val align = if (msg.isFromMe) Alignment.End else Alignment.Start
    val bg = if (msg.isFromMe) Color(0xFF3A0D18) else AmoledSurface

    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = align) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(bg)
                .padding(10.dp)
                .widthIn(max = 290.dp)
        ) {
            Column {
                if (!msg.isFromMe && msg.senderName.isNotBlank()) {
                    Text(msg.senderName, color = CrimsonAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                if (msg.isDeletedBySender) {
                    Text("[Dihapus Pengirim - Anti-Delete]", color = CrimsonAccent, fontSize = 11.sp)
                }
                if (msg.isViewOnce) {
                    Text("[View-Once Tersimpan]", color = Color(0xFF34D399), fontSize = 11.sp)
                }
                Text(msg.body, color = TextPrimary, fontSize = 14.sp)
                if (msg.mediaPath != null) {
                    Text("File: ${msg.mediaPath}", color = TextMuted, fontSize = 10.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrivacySettingsScreen(pinManager: PinLockManager, onBack: () -> Unit) {
    val privacy by EngineHolder.privacy.collectAsState()
    var newPin by remember { mutableStateOf("") }
    var hasPin by remember { mutableStateOf(pinManager.hasPin()) }

    Scaffold(
        containerColor = AmoledBlack,
        topBar = {
            TopAppBar(
                title = { Text("GB Privasi & Keamanan") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AmoledBlack)
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier.fillMaxSize().padding(pad).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PrivacyToggle("Ghost Mode (Sembunyikan online & centang biru)", privacy.ghostMode) {
                EngineHolder.updatePrivacy(privacy.copy(ghostMode = it))
            }
            PrivacyToggle("Anti-Delete Pesan", privacy.antiDelete) {
                EngineHolder.updatePrivacy(privacy.copy(antiDelete = it))
            }
            PrivacyToggle("View-Once Saver (Simpan foto/video 1x lihat)", privacy.viewOnceSaver) {
                EngineHolder.updatePrivacy(privacy.copy(viewOnceSaver = it))
            }
            PrivacyToggle("Android Pairing Mode (Untuk kunci View-Once)", privacy.androidPairingMode) {
                EngineHolder.updatePrivacy(privacy.copy(androidPairingMode = it))
            }
            PrivacyToggle("Freeze Last Seen", privacy.freezeLastSeen) {
                EngineHolder.updatePrivacy(privacy.copy(freezeLastSeen = it))
            }

            HorizontalDivider(color = Color(0xFF1F1F24))
            Text("App Lock (PIN)", fontWeight = FontWeight.Bold, color = TextPrimary)
            OutlinedTextField(
                value = newPin,
                onValueChange = { newPin = it },
                label = { Text("Setel PIN Baru (4-6 digit)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        if (newPin.length >= 4) {
                            pinManager.setPin(newPin)
                            hasPin = true
                            newPin = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonAccent)
                ) {
                    Text("Simpan PIN")
                }
                if (hasPin) {
                    OutlinedButton(onClick = {
                        pinManager.clearPin()
                        hasPin = false
                    }) {
                        Text("Hapus PIN")
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacyToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = TextPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedTrackColor = CrimsonAccent)
        )
    }
}

private fun generateQrBitmap(content: String, size: Int = 512): Bitmap? {
    return try {
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
        for (x in 0 until size) {
            for (y in 0 until size) {
                bmp.setPixel(x, y, if (matrix[x, y]) AndroidColor.BLACK else AndroidColor.WHITE)
            }
        }
        bmp
    } catch (_: Exception) {
        null
    }
}
