package com.zapfast.android.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zapfast.android.data.EngineHolder
import com.zapfast.android.data.PinLockManager
import uniffi.zapfast_core.*

@Composable
fun PinLockScreen(pinManager: PinLockManager, onUnlocked: () -> Unit) {
    var pinInput by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WaColors.BgDark)
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.Lock, contentDescription = null, tint = WaColors.WaGreen, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(16.dp))
        Text("ZapFast Terkunci", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = WaColors.TextPrimary)
        Text("Masukkan PIN keamanan Anda", color = WaColors.TextSecondary, fontSize = 14.sp)
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            value = pinInput,
            onValueChange = { pinInput = it; error = false },
            label = { Text("PIN") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            isError = error,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = WaColors.WaGreen,
                unfocusedBorderColor = WaColors.Divider,
                focusedTextColor = WaColors.TextPrimary,
                unfocusedTextColor = WaColors.TextPrimary
            )
        )
        if (error) {
            Spacer(Modifier.height(8.dp))
            Text("PIN salah", color = WaColors.Crimson, fontSize = 13.sp)
        }
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = {
                if (pinManager.verifyPin(pinInput)) onUnlocked() else error = true
            },
            colors = ButtonDefaults.buttonColors(containerColor = WaColors.WaGreen),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Buka Kunci", color = Color.Black, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun PairingScreen(onOpenSettings: () -> Unit) {
    val qrCode by EngineHolder.qrCode.collectAsState()
    val pairingCode by EngineHolder.pairingCode.collectAsState()
    val connState by EngineHolder.connectionState.collectAsState()
    val lastError by EngineHolder.lastError.collectAsState()
    val clipboard = LocalClipboardManager.current
    var phoneInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WaColors.BgDark)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Shield, contentDescription = null, tint = WaColors.WaGreen)
                Spacer(Modifier.width(8.dp))
                Text("ZapFast Plus", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = WaColors.TextPrimary)
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Default.Settings, contentDescription = "Settings", tint = WaColors.TextSecondary)
            }
        }

        Spacer(Modifier.height(16.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = WaColors.SurfaceCard),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Tautkan ke WhatsApp", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = WaColors.TextPrimary)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Berjalan sebagai Perangkat Tertaut. WhatsApp utama di HP tetap aktif & aman.",
                    color = WaColors.TextSecondary,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(16.dp))

                OutlinedTextField(
                    value = phoneInput,
                    onValueChange = { phoneInput = it },
                    label = { Text("Nomor WhatsApp (cth: 628123456789)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = WaColors.WaGreen,
                        unfocusedBorderColor = WaColors.Divider,
                        focusedTextColor = WaColors.TextPrimary,
                        unfocusedTextColor = WaColors.TextPrimary
                    )
                )
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { EngineHolder.startSession(phoneInput) },
                        colors = ButtonDefaults.buttonColors(containerColor = WaColors.WaGreen),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Kode Pairing", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { EngineHolder.startSession(null) },
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Scan QR", color = WaColors.TextPrimary)
                    }
                }

                Spacer(Modifier.height(16.dp))
                Text(connState, color = WaColors.WaGreen, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                lastError?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, color = WaColors.Crimson, fontSize = 12.sp)
                }

                pairingCode?.let { code ->
                    Spacer(Modifier.height(16.dp))
                    Card(colors = CardDefaults.cardColors(containerColor = WaColors.BgDark)) {
                        Column(
                            Modifier.padding(16.dp).fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Kode Pairing Anda:", color = WaColors.TextSecondary, fontSize = 12.sp)
                            Spacer(Modifier.height(6.dp))
                            Text(code, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = WaColors.WaGreen, letterSpacing = 4.sp)
                            Spacer(Modifier.height(10.dp))
                            TextButton(onClick = { clipboard.setText(AnnotatedString(code)) }) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, tint = WaColors.WaGreen, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Salin Kode", color = WaColors.WaGreen)
                            }
                        }
                    }
                }

                qrCode?.let { raw ->
                    Spacer(Modifier.height(16.dp))
                    val bmp = remember(raw) { generateQrBitmap(raw) }
                    bmp?.let {
                        Image(
                            bitmap = it.asImageBitmap(),
                            contentDescription = "QR",
                            modifier = Modifier
                                .size(220.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White)
                                .padding(8.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatRoomScreen(
    chatJid: String,
    chatTitle: String,
    allChats: List<ChatSummary>,
    onBack: () -> Unit
) {
    val messages by EngineHolder.messages.collectAsState()
    val privacy by EngineHolder.privacy.collectAsState()
    val quickReplies by EngineHolder.quickReplies.collectAsState()
    var text by remember { mutableStateOf("") }
    var showQuickPicker by remember { mutableStateOf(false) }
    var selectedMsg by remember { mutableStateOf<ChatMessage?>(null) }
    var translatedText by remember { mutableStateOf<Pair<String, String>?>(null) }
    var forwardMsg by remember { mutableStateOf<ChatMessage?>(null) }
    var replyingTo by remember { mutableStateOf<ChatMessage?>(null) }
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WaColors.BgDark)
    ) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = WaColors.TopBar),
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali", tint = WaColors.TextPrimary)
                }
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ContactAvatar(title = chatTitle, isGroup = chatJid.endsWith("@g.us"), size = 38.dp)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(chatTitle, color = WaColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (privacy.ghostMode) "Ghost Mode Aktif" else "Online",
                            color = if (privacy.ghostMode) WaColors.Crimson else WaColors.WaGreen,
                            fontSize = 11.sp
                        )
                    }
                }
            },
            actions = {
                IconButton(onClick = { EngineHolder.updatePrivacy(privacy.copy(screenBlur = !privacy.screenBlur)) }) {
                    Icon(
                        Icons.Default.BlurOn,
                        contentDescription = "Blur",
                        tint = if (privacy.screenBlur) WaColors.WaGreen else WaColors.TextSecondary
                    )
                }
                if (privacy.ghostMode) {
                    Icon(Icons.Default.VisibilityOff, contentDescription = "Ghost", tint = WaColors.Crimson, modifier = Modifier.padding(end = 12.dp).size(20.dp))
                }
            }
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(vertical = 10.dp)
        ) {
            items(messages, key = { it.id }) { msg ->
                val isGroup = chatJid.endsWith("@g.us")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (msg.isFromMe) Arrangement.End else Arrangement.Start
                ) {
                    Surface(
                        color = if (msg.isFromMe) WaColors.BubbleOut else WaColors.BubbleIn,
                        shape = RoundedCornerShape(
                            topStart = if (msg.isFromMe) 12.dp else 4.dp,
                            topEnd = if (msg.isFromMe) 4.dp else 12.dp,
                            bottomStart = 12.dp,
                            bottomEnd = 12.dp
                        ),
                        modifier = Modifier
                            .widthIn(max = 295.dp)
                            .clickable { selectedMsg = msg }
                    ) {
                        Column(Modifier.padding(horizontal = 11.dp, vertical = 7.dp)) {
                            if (isGroup && !msg.isFromMe && msg.senderName.isNotBlank()) {
                                Text(msg.senderName, color = WaColors.WaGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(2.dp))
                            }
                            if (msg.isViewOnce) {
                                Text("🔥 View-Once Tersimpan", color = Color(0xFFFFB74D), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(4.dp))
                            }
                            msg.mediaPath?.let { path ->
                                LocalImagePreview(path = path)
                                Spacer(Modifier.height(6.dp))
                            }
                            if (msg.isDeletedBySender) {
                                Text("🚫 Dihapus pengirim (Anti-Delete)", color = Color(0xFFFF8A80), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(2.dp))
                            }
                            Text(
                                msg.body,
                                color = WaColors.TextPrimary,
                                fontSize = 15.sp,
                                modifier = if (privacy.screenBlur) Modifier.blur(10.dp) else Modifier
                            )

                            if (translatedText?.first == msg.id) {
                                Spacer(Modifier.height(6.dp))
                                HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "🌐 ${translatedText?.second}",
                                    color = Color(0xFFA7F3D0),
                                    fontSize = 13.sp
                                )
                            }

                            Spacer(Modifier.height(2.dp))
                            Row(
                                modifier = Modifier.align(Alignment.End),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(formatTimeShort(msg.timestamp), color = WaColors.TextSecondary, fontSize = 11.sp)
                                if (msg.isFromMe) {
                                    Spacer(Modifier.width(4.dp))
                                    Icon(Icons.Default.DoneAll, contentDescription = null, tint = Color(0xFF53BDEB), modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showQuickPicker && quickReplies.isNotEmpty()) {
            Surface(color = WaColors.TopBar, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    quickReplies.forEach { qr ->
                        AssistChip(
                            onClick = {
                                text = qr.replyText
                                showQuickPicker = false
                            },
                            label = { Text("/${qr.shortcut}", color = WaColors.WaGreen) }
                        )
                    }
                }
            }
        }

        replyingTo?.let { q ->
            Surface(color = WaColors.TopBar, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(34.dp)
                            .background(WaColors.WaGreen, RoundedCornerShape(2.dp))
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (q.isFromMe) "Saya" else q.senderName.ifBlank { q.senderJid.substringBefore("@") },
                            color = WaColors.WaGreen,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(q.body, color = WaColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { replyingTo = null }) {
                        Icon(Icons.Default.Close, contentDescription = "Batal", tint = WaColors.TextSecondary)
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(WaColors.BgDark)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = WaColors.SurfaceCard,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 8.dp)
                ) {
                    IconButton(onClick = { showQuickPicker = !showQuickPicker }) {
                        Icon(Icons.Default.FlashOn, contentDescription = "Quick Reply", tint = WaColors.WaGreen)
                    }
                    TextField(
                        value = text,
                        onValueChange = {
                            text = it
                            if (it.startsWith("/") && it.length > 1) {
                                val matched = quickReplies.find { q -> "/${q.shortcut}" == it.trim() }
                                if (matched != null) text = matched.replyText
                            }
                        },
                        placeholder = { Text("Pesan", color = WaColors.TextSecondary) },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            focusedTextColor = WaColors.TextPrimary,
                            unfocusedTextColor = WaColors.TextPrimary
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            FloatingActionButton(
                onClick = {
                    val q = replyingTo
                    if (q != null) {
                        EngineHolder.sendReply(chatJid, text, q.id, q.senderJid, q.body)
                        replyingTo = null
                    } else {
                        EngineHolder.sendText(chatJid, text)
                    }
                    text = ""
                },
                containerColor = WaColors.WaGreen,
                shape = CircleShape,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Kirim", tint = Color.Black)
            }
        }
    }

    selectedMsg?.let { msg ->
        AlertDialog(
            onDismissRequest = { selectedMsg = null },
            containerColor = WaColors.SurfaceCard,
            title = { Text("Aksi Pesan", color = WaColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        listOf("❤️", "👍", "😂", "😮", "😢", "🙏").forEach { emoji ->
                            Text(
                                emoji,
                                fontSize = 22.sp,
                                modifier = Modifier
                                    .clickable {
                                        EngineHolder.sendReaction(chatJid, msg.id, msg.isFromMe, emoji)
                                        selectedMsg = null
                                    }
                                    .padding(4.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = WaColors.Divider)
                    TextButton(onClick = {
                        replyingTo = msg
                        selectedMsg = null
                    }) {
                        Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null, tint = WaColors.WaGreen)
                        Spacer(Modifier.width(10.dp))
                        Text("Balas (Quote)", color = WaColors.TextPrimary)
                    }
                    TextButton(onClick = {
                        EngineHolder.translateText(msg.body) { res ->
                            translatedText = msg.id to res
                        }
                        selectedMsg = null
                    }) {
                        Icon(Icons.Default.Translate, contentDescription = null, tint = WaColors.WaGreen)
                        Spacer(Modifier.width(10.dp))
                        Text("Terjemahkan (Inline)", color = WaColors.TextPrimary)
                    }
                    TextButton(onClick = {
                        forwardMsg = msg
                        selectedMsg = null
                    }) {
                        Icon(Icons.Default.Forward, contentDescription = null, tint = WaColors.WaGreen)
                        Spacer(Modifier.width(10.dp))
                        Text("Teruskan Tanpa Tag Forwarded", color = WaColors.TextPrimary)
                    }
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(msg.body))
                        selectedMsg = null
                    }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, tint = WaColors.TextSecondary)
                        Spacer(Modifier.width(10.dp))
                        Text("Salin Teks", color = WaColors.TextPrimary)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedMsg = null }) { Text("Tutup", color = WaColors.TextSecondary) }
            }
        )
    }

    forwardMsg?.let { msg ->
        AlertDialog(
            onDismissRequest = { forwardMsg = null },
            containerColor = WaColors.SurfaceCard,
            title = { Text("Teruskan Tanpa Tag ke...", color = WaColors.TextPrimary) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(allChats) { target ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    EngineHolder.sendText(target.jid, msg.body)
                                    forwardMsg = null
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ContactAvatar(title = target.title, isGroup = target.jid.endsWith("@g.us"), size = 36.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(target.title, color = WaColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { forwardMsg = null }) { Text("Batal", color = WaColors.TextSecondary) }
            }
        )
    }
}
