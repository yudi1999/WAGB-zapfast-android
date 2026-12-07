package com.zapfast.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.zapfast.android.data.EngineHolder
import com.zapfast.android.data.PinLockManager
import com.zapfast.android.service.ZapFastService
import com.zapfast.android.ui.*
import uniffi.zapfast_core.ChatSummary

class MainActivity : ComponentActivity() {
    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        ContextCompat.startForegroundService(this, Intent(this, ZapFastService::class.java))
        EngineHolder.init(applicationContext)
        val pinManager = PinLockManager(applicationContext)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = WaColors.WaGreen,
                    background = WaColors.BgDark,
                    surface = WaColors.TopBar,
                    onBackground = WaColors.TextPrimary,
                    onSurface = WaColors.TextPrimary
                )
            ) {
                ZapFastRoot(pinManager)
            }
        }
    }
}

@Composable
fun ZapFastRoot(pinManager: PinLockManager) {
    var unlocked by remember { mutableStateOf(!pinManager.hasPin()) }
    var showSettings by remember { mutableStateOf(false) }
    val isConnected by EngineHolder.isConnected.collectAsState()
    val hasSession by EngineHolder.hasSession.collectAsState()
    val activeChatJid by EngineHolder.activeChatJid.collectAsState()
    val chats by EngineHolder.chats.collectAsState()

    if (!unlocked) {
        PinLockScreen(pinManager = pinManager, onUnlocked = { unlocked = true })
        return
    }

    if (showSettings) {
        PrivacySettingsScreen(pinManager = pinManager, onBack = { showSettings = false })
        return
    }

    if (!isConnected && !hasSession) {
        PairingScreen(onOpenSettings = { showSettings = true })
        return
    }

    if (activeChatJid != null) {
        val jid = activeChatJid!!
        val title = chats.find { it.jid == jid }?.title ?: jid.substringBefore("@")
        ChatRoomScreen(
            chatJid = jid,
            chatTitle = title,
            allChats = chats,
            onBack = { EngineHolder.openChat(null) }
        )
    } else {
        WhatsAppHomeScreen(onOpenSettings = { showSettings = true })
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun WhatsAppHomeScreen(onOpenSettings: () -> Unit) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedFilter by remember { mutableIntStateOf(0) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showNewChatDialog by remember { mutableStateOf(false) }
    var newPhoneInput by remember { mutableStateOf("") }

    val chats by EngineHolder.chats.collectAsState()
    val statuses by EngineHolder.statuses.collectAsState()
    val privacy by EngineHolder.privacy.collectAsState()
    val isConnected by EngineHolder.isConnected.collectAsState()
    val connState by EngineHolder.connectionState.collectAsState()

    val filteredChats = remember(chats, selectedFilter, searchQuery) {
        chats.filter { chat ->
            val matchFilter = when (selectedFilter) {
                1 -> !chat.isArchived && chat.unreadCount > 0
                2 -> !chat.isArchived && chat.jid.endsWith("@g.us")
                3 -> chat.isArchived
                else -> !chat.isArchived
            }
            val matchQuery = searchQuery.isBlank() ||
                chat.title.contains(searchQuery, ignoreCase = true) ||
                chat.lastMessage.contains(searchQuery, ignoreCase = true)
            matchFilter && matchQuery
        }
    }
    var longPressedChat by remember { mutableStateOf<ChatSummary?>(null) }

    Scaffold(
        containerColor = WaColors.BgDark,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = WaColors.TopBar),
                    title = {
                        if (showSearch) {
                            TextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Cari chat atau pesan...", color = WaColors.TextSecondary) },
                                singleLine = true,
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent,
                                    focusedTextColor = WaColors.TextPrimary,
                                    unfocusedTextColor = WaColors.TextPrimary
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("ZapFast", color = WaColors.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (isConnected) WaColors.WaGreen else Color(0xFFF59E0B))
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            EngineHolder.updatePrivacy(privacy.copy(screenBlur = !privacy.screenBlur))
                        }) {
                            Icon(
                                Icons.Default.BlurOn,
                                contentDescription = "Screen Blur",
                                tint = if (privacy.screenBlur) WaColors.WaGreen else WaColors.TextSecondary
                            )
                        }
                        IconButton(onClick = {
                            EngineHolder.updatePrivacy(privacy.copy(ghostMode = !privacy.ghostMode))
                        }) {
                            Icon(
                                Icons.Default.VisibilityOff,
                                contentDescription = "Toggle Ghost",
                                tint = if (privacy.ghostMode) WaColors.Crimson else WaColors.TextSecondary
                            )
                        }
                        IconButton(onClick = {
                            showSearch = !showSearch
                            if (!showSearch) searchQuery = ""
                        }) {
                            Icon(
                                if (showSearch) Icons.Default.Close else Icons.Default.Search,
                                contentDescription = "Cari",
                                tint = WaColors.TextPrimary
                            )
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Pengaturan", tint = WaColors.TextPrimary)
                        }
                    }
                )
                if (!isConnected) {
                    Surface(color = Color(0xFF1E293B), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "⏳ $connState",
                            color = Color(0xFFFBBF24),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = WaColors.TopBar) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Chat, contentDescription = null) },
                    label = { Text("Chat") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = WaColors.WaGreen,
                        selectedTextColor = WaColors.TextPrimary,
                        indicatorColor = WaColors.ChipSelected,
                        unselectedIconColor = WaColors.TextSecondary,
                        unselectedTextColor = WaColors.TextSecondary
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.DonutLarge, contentDescription = null) },
                    label = { Text("Pembaruan") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = WaColors.WaGreen,
                        selectedTextColor = WaColors.TextPrimary,
                        indicatorColor = WaColors.ChipSelected,
                        unselectedIconColor = WaColors.TextSecondary,
                        unselectedTextColor = WaColors.TextSecondary
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Build, contentDescription = null) },
                    label = { Text("GB Tools") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = WaColors.WaGreen,
                        selectedTextColor = WaColors.TextPrimary,
                        indicatorColor = WaColors.ChipSelected,
                        unselectedIconColor = WaColors.TextSecondary,
                        unselectedTextColor = WaColors.TextSecondary
                    )
                )
            }
        },
        floatingActionButton = {
            if (selectedTab == 0) {
                FloatingActionButton(
                    onClick = { showNewChatDialog = true },
                    containerColor = WaColors.WaGreen,
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Default.AddComment, contentDescription = "Chat Baru", tint = Color.Black)
                }
            }
        }
    ) { pad ->
        Box(modifier = Modifier.padding(pad).fillMaxSize()) {
            when (selectedTab) {
                0 -> {
                    Column(Modifier.fillMaxSize()) {
                        if (!isConnected) {
                            Surface(
                                color = WaColors.Crimson.copy(alpha = 0.18f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { EngineHolder.logout() }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "$connState — Ketuk di sini untuk Login / QR Ulang",
                                        color = Color(0xFFFF8A80),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(Icons.Default.QrCode2, contentDescription = null, tint = Color(0xFFFF8A80), modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("Semua", "Belum Dibaca", "Grup", "Arsip").forEachIndexed { idx, label ->
                                FilterChip(
                                    selected = selectedFilter == idx,
                                    onClick = { selectedFilter = idx },
                                    label = { Text(label, fontSize = 12.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = WaColors.ChipSelected,
                                        selectedLabelColor = WaColors.WaGreen,
                                        containerColor = WaColors.SurfaceCard,
                                        labelColor = WaColors.TextSecondary
                                    ),
                                    border = null
                                )
                            }
                        }

                        if (filteredChats.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("Menunggu sinkronisasi chat & pesan masuk...", color = WaColors.TextSecondary, fontSize = 14.sp)
                            }
                        } else {
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                items(filteredChats, key = { it.jid }) { chat ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .combinedClickable(
                                                onClick = { EngineHolder.openChat(chat.jid) },
                                                onLongClick = { longPressedChat = chat }
                                            )
                                            .padding(horizontal = 14.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        ContactAvatar(title = chat.title, isGroup = chat.jid.endsWith("@g.us"), size = 50.dp)
                                        Spacer(Modifier.width(14.dp))
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .then(if (privacy.screenBlur) Modifier.blur(10.dp) else Modifier)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                                    if (chat.isPinned) {
                                                        Icon(Icons.Default.PushPin, contentDescription = null, tint = WaColors.WaGreen, modifier = Modifier.size(14.dp).padding(end = 4.dp))
                                                    }
                                                    Text(
                                                        text = chat.title,
                                                        color = WaColors.TextPrimary,
                                                        fontSize = 16.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = formatTimeShort(chat.lastTimestamp),
                                                    color = if (chat.unreadCount > 0) WaColors.WaGreen else WaColors.TextSecondary,
                                                    fontSize = 12.sp
                                                )
                                            }
                                            Spacer(Modifier.height(3.dp))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = chat.lastMessage.ifBlank { "Ketuk untuk melihat chat" },
                                                    color = WaColors.TextSecondary,
                                                    fontSize = 14.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (chat.unreadCount > 0) {
                                                    Spacer(Modifier.width(8.dp))
                                                    Box(
                                                        modifier = Modifier
                                                            .defaultMinSize(minWidth = 22.dp, minHeight = 22.dp)
                                                            .clip(CircleShape)
                                                            .background(WaColors.WaGreen)
                                                            .padding(horizontal = 6.dp),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Text("${chat.unreadCount}", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    if (statuses.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                            Text(
                                "Belum ada Status kontak yang tertangkap.\nMode Anonymous & Anti-Delete Status aktif otomatis.",
                                color = WaColors.TextSecondary,
                                fontSize = 14.sp
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(statuses, key = { it.id }) { st ->
                                Card(colors = CardDefaults.cardColors(containerColor = WaColors.SurfaceCard)) {
                                    Column(Modifier.padding(14.dp)) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text(st.senderName, color = WaColors.TextPrimary, fontWeight = FontWeight.Bold)
                                            Text(formatTimeShort(st.timestamp), color = WaColors.TextSecondary, fontSize = 12.sp)
                                        }
                                        if (st.isDeleted) {
                                            Text("🚫 Status dihapus pengirim (Anti-Delete)", color = WaColors.Crimson, fontSize = 12.sp)
                                        }
                                        st.mediaPath?.let { p ->
                                            Spacer(Modifier.height(8.dp))
                                            LocalImagePreview(path = p)
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text(st.body, color = WaColors.TextPrimary, fontSize = 14.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> GbToolsTab(onOpenPrivacy = onOpenSettings)
            }
        }
    }

    longPressedChat?.let { chat ->
        AlertDialog(
            onDismissRequest = { longPressedChat = null },
            containerColor = WaColors.SurfaceCard,
            title = { Text(chat.title, color = WaColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        EngineHolder.setChatPinned(chat.jid, !chat.isPinned)
                        longPressedChat = null
                    }) {
                        Icon(Icons.Default.PushPin, contentDescription = null, tint = WaColors.WaGreen)
                        Spacer(Modifier.width(10.dp))
                        Text(if (chat.isPinned) "Lepas Sematan" else "Sematkan Chat (Pin)", color = WaColors.TextPrimary)
                    }
                    TextButton(onClick = {
                        EngineHolder.setChatArchived(chat.jid, !chat.isArchived)
                        longPressedChat = null
                    }) {
                        Icon(Icons.Default.Archive, contentDescription = null, tint = WaColors.WaGreen)
                        Spacer(Modifier.width(10.dp))
                        Text(if (chat.isArchived) "Keluarkan dari Arsip" else "Arsipkan Chat", color = WaColors.TextPrimary)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { longPressedChat = null }) { Text("Tutup", color = WaColors.TextSecondary) }
            }
        )
    }

    if (showNewChatDialog) {
        AlertDialog(
            onDismissRequest = { showNewChatDialog = false },
            containerColor = WaColors.SurfaceCard,
            title = { Text("Chat Tanpa Simpan Nomor", color = WaColors.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = newPhoneInput,
                    onValueChange = { newPhoneInput = it },
                    label = { Text("Nomor HP (08xxx atau 628xxx)") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val jid = normalizePhoneToJid(newPhoneInput)
                        showNewChatDialog = false
                        newPhoneInput = ""
                        EngineHolder.openChat(jid)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WaColors.WaGreen)
                ) { Text("Buka Chat", color = Color.Black) }
            },
            dismissButton = {
                TextButton(onClick = { showNewChatDialog = false }) { Text("Batal", color = WaColors.TextSecondary) }
            }
        )
    }
}

@Composable
fun GbToolsTab(onOpenPrivacy: () -> Unit) {
    val quickReplies by EngineHolder.quickReplies.collectAsState()
    val autoReplies by EngineHolder.autoReplies.collectAsState()
    val scheduledMessages by EngineHolder.scheduledMessages.collectAsState()
    val chats by EngineHolder.chats.collectAsState()
    val privacy by EngineHolder.privacy.collectAsState()

    var qrCodeKey by remember { mutableStateOf("") }
    var qrBody by remember { mutableStateOf("") }
    var arKey by remember { mutableStateOf("") }
    var arBody by remember { mutableStateOf("") }
    var schedPhone by remember { mutableStateOf("") }
    var schedBody by remember { mutableStateOf("") }
    var schedMinutes by remember { mutableStateOf("5") }
    var bcBody by remember { mutableStateOf("") }
    var bcSelected by remember { mutableStateOf(setOf<String>()) }
    var bcStatus by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { EngineHolder.refreshScheduledMessages() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Button(
            onClick = onOpenPrivacy,
            colors = ButtonDefaults.buttonColors(containerColor = WaColors.Crimson),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Default.Shield, contentDescription = null, tint = Color.White)
            Spacer(Modifier.width(8.dp))
            Text("Pengaturan GB Privasi & App Lock", color = Color.White, fontWeight = FontWeight.Bold)
        }

        Card(colors = CardDefaults.cardColors(containerColor = WaColors.SurfaceCard)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("⚡ Quick Reply (/shortcut)", color = WaColors.WaGreen, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = qrCodeKey, onValueChange = { qrCodeKey = it }, label = { Text("Shortcut (cth: rek)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = qrBody, onValueChange = { qrBody = it }, label = { Text("Isi Balasan") }, modifier = Modifier.fillMaxWidth())
                Button(
                    onClick = {
                        EngineHolder.saveQuickReply(qrCodeKey, qrBody)
                        qrCodeKey = ""
                        qrBody = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WaColors.WaGreen)
                ) { Text("Simpan Quick Reply", color = Color.Black) }
                quickReplies.forEach { item ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("/${item.shortcut} → ${item.replyText}", color = WaColors.TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        IconButton(onClick = { EngineHolder.deleteQuickReply(item.shortcut) }) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = WaColors.Crimson)
                        }
                    }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = WaColors.SurfaceCard)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("🤖 Auto-Reply (Cooldown 5 Menit)", color = WaColors.WaGreen, fontWeight = FontWeight.Bold)
                    Switch(
                        checked = privacy.autoReplyEnabled,
                        onCheckedChange = { EngineHolder.updatePrivacy(privacy.copy(autoReplyEnabled = it)) }
                    )
                }
                OutlinedTextField(value = arKey, onValueChange = { arKey = it }, label = { Text("Keyword (atau * untuk semua)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = arBody, onValueChange = { arBody = it }, label = { Text("Balasan Otomatis") }, modifier = Modifier.fillMaxWidth())
                Button(
                    onClick = {
                        EngineHolder.addAutoReply(arKey, arBody)
                        arKey = ""
                        arBody = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WaColors.WaGreen)
                ) { Text("Tambah Rule", color = Color.Black) }
                autoReplies.forEach { r ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("[${r.keyword}] → ${r.replyText}", color = WaColors.TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        IconButton(onClick = { EngineHolder.deleteAutoReply(r.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = WaColors.Crimson)
                        }
                    }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = WaColors.SurfaceCard)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("⏰ Pesan Terjadwal (Scheduled)", color = WaColors.WaGreen, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = schedPhone, onValueChange = { schedPhone = it }, label = { Text("Nomor HP (08xxx / 628xxx)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = schedBody, onValueChange = { schedBody = it }, label = { Text("Isi Pesan Terjadwal") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = schedMinutes, onValueChange = { schedMinutes = it.filter(Char::isDigit) }, label = { Text("Kirim dalam (menit)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(
                    onClick = {
                        if (schedPhone.isNotBlank() && schedBody.isNotBlank()) {
                            EngineHolder.addScheduledMessage(
                                normalizePhoneToJid(schedPhone),
                                schedBody,
                                schedMinutes.toLongOrNull() ?: 5L
                            )
                            schedPhone = ""
                            schedBody = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WaColors.WaGreen)
                ) { Text("Jadwalkan Pesan", color = Color.Black) }
                scheduledMessages.forEach { sm ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${sm.chatJid.substringBefore("@")}: ${sm.body} (${formatTimeShort(sm.sendAt)})", color = WaColors.TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        IconButton(onClick = { EngineHolder.deleteScheduledMessage(sm.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = WaColors.Crimson)
                        }
                    }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = WaColors.SurfaceCard)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("📢 Broadcast Multi-Chat (${bcSelected.size} dipilih)", color = WaColors.WaGreen, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = bcBody, onValueChange = { bcBody = it }, label = { Text("Pesan Broadcast") }, modifier = Modifier.fillMaxWidth())
                chats.take(15).forEach { c ->
                    val checked = bcSelected.contains(c.jid)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                bcSelected = if (checked) bcSelected - c.jid else bcSelected + c.jid
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = checked, onCheckedChange = {
                            bcSelected = if (it) bcSelected + c.jid else bcSelected - c.jid
                        })
                        Text(c.title, color = WaColors.TextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Button(
                    onClick = {
                        if (bcSelected.isNotEmpty() && bcBody.isNotBlank()) {
                            EngineHolder.sendBroadcast(bcSelected.toList(), bcBody)
                            bcStatus = "Mengirim ke ${bcSelected.size} chat (jeda aman 1.2 detik)..."
                            bcBody = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WaColors.WaGreen)
                ) { Text("Kirim Broadcast", color = Color.Black) }
                if (bcStatus.isNotEmpty()) Text(bcStatus, color = WaColors.WaGreen, fontSize = 12.sp)
            }
        }

        OutlinedButton(
            onClick = { EngineHolder.logout() },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Putuskan Tautan / Tautkan Ulang QR", color = WaColors.Crimson)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacySettingsScreen(pinManager: PinLockManager, onBack: () -> Unit) {
    val privacy by EngineHolder.privacy.collectAsState()
    var newPin by remember { mutableStateOf("") }
    var hasPin by remember { mutableStateOf(pinManager.hasPin()) }
    var pinStatus by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WaColors.BgDark)
            .verticalScroll(rememberScrollState())
    ) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = WaColors.TopBar),
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali", tint = WaColors.TextPrimary)
                }
            },
            title = { Text("GB Privasi & Keamanan", color = WaColors.TextPrimary) }
        )
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PrivacyToggle("Ghost Mode", "Blokir centang biru, played & typing", privacy.ghostMode) {
                EngineHolder.updatePrivacy(privacy.copy(ghostMode = it))
            }
            PrivacyToggle("Anti-Delete Pesan & Status", "Simpan lokal pesan/status yang dihapus", privacy.antiDelete) {
                EngineHolder.updatePrivacy(privacy.copy(antiDelete = it))
            }
            PrivacyToggle("View-Once Saver", "Simpan foto/video sekali lihat", privacy.viewOnceSaver) {
                EngineHolder.updatePrivacy(privacy.copy(viewOnceSaver = it))
            }
            PrivacyToggle("Android Pairing Mode", "Profil ANDROID_PHONE untuk kunci View-Once", privacy.androidPairingMode) {
                EngineHolder.updatePrivacy(privacy.copy(androidPairingMode = it))
            }
            PrivacyToggle("Freeze Last Seen", "Bekukan status online/last seen", privacy.freezeLastSeen) {
                EngineHolder.updatePrivacy(privacy.copy(freezeLastSeen = it))
            }
            PrivacyToggle("Read Receipt on Reply", "Centang biru terkirim hanya setelah membalas", privacy.readOnReply) {
                EngineHolder.updatePrivacy(privacy.copy(readOnReply = it))
            }
            PrivacyToggle("Screen Blur", "Kaburkan nama & teks chat di tempat umum", privacy.screenBlur) {
                EngineHolder.updatePrivacy(privacy.copy(screenBlur = it))
            }
            PrivacyToggle("Internal DND Mode", "Putuskan koneksi WA sementara (baca offline)", privacy.dndMode) {
                EngineHolder.updatePrivacy(privacy.copy(dndMode = it))
            }

            HorizontalDivider(color = WaColors.Divider)
            Text("App Lock (PIN)", fontWeight = FontWeight.Bold, color = WaColors.WaGreen)
            OutlinedTextField(
                value = newPin,
                onValueChange = { newPin = it },
                label = { Text("Setel PIN Baru (4-6 digit)") },
                visualTransformation = PasswordVisualTransformation(),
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
                            pinStatus = "PIN disimpan"
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WaColors.WaGreen)
                ) { Text("Simpan PIN", color = Color.Black) }
                if (hasPin) {
                    OutlinedButton(onClick = {
                        pinManager.clearPin()
                        hasPin = false
                        pinStatus = "PIN dinonaktifkan"
                    }) { Text("Hapus PIN", color = WaColors.TextPrimary) }
                }
            }
            if (pinStatus.isNotEmpty()) Text(pinStatus, color = WaColors.WaGreen, fontSize = 13.sp)
        }
    }
}

@Composable
fun PrivacyToggle(title: String, subtitle: String, checked: Boolean, onChanged: (Boolean) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = WaColors.SurfaceCard)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, color = WaColors.TextPrimary)
                Text(subtitle, fontSize = 12.sp, color = WaColors.TextSecondary)
            }
            Switch(
                checked = checked,
                onCheckedChange = onChanged,
                colors = SwitchDefaults.colors(checkedThumbColor = WaColors.WaGreen, checkedTrackColor = WaColors.ChipSelected)
            )
        }
    }
}
