package com.zapfast.android.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Group
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object WaColors {
    val BgBlack = Color(0xFF000000)
    val BgDark = Color(0xFF0B141A)
    val TopBar = Color(0xFF111B21)
    val SurfaceCard = Color(0xFF1F2C34)
    val BubbleOut = Color(0xFF005C4B)
    val BubbleIn = Color(0xFF1F2C34)
    val WaGreen = Color(0xFF00A884)
    val Crimson = Color(0xFFDC143C)
    val TextPrimary = Color(0xFFE9EDEF)
    val TextSecondary = Color(0xFF8696A0)
    val Divider = Color(0xFF222E35)
    val ChipSelected = Color(0xFF0A332C)
}

private val AvatarPalette = listOf(
    Color(0xFF00A884),
    Color(0xFF3B82F6),
    Color(0xFF8B5CF6),
    Color(0xFFEC4899),
    Color(0xFFF59E0B),
    Color(0xFF10B981),
    Color(0xFFEF4444)
)

@Composable
fun ContactAvatar(title: String, isGroup: Boolean, size: Dp = 48.dp) {
    val bgColor = remember(title) {
        AvatarPalette[abs(title.hashCode()) % AvatarPalette.size]
    }
    val initials = remember(title) {
        val clean = title.trim()
        if (clean.isEmpty()) "?"
        else clean.split(" ").filter { it.isNotBlank() }.take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
            .ifEmpty { clean.take(2).uppercase() }
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (isGroup) Color(0xFF2A3942) else bgColor),
        contentAlignment = Alignment.Center
    ) {
        if (isGroup) {
            Icon(Icons.Default.Group, contentDescription = null, tint = WaColors.TextPrimary, modifier = Modifier.size(size * 0.55f))
        } else {
            Text(
                text = initials,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.36f).sp
            )
        }
    }
}

@Composable
fun LocalImagePreview(path: String, modifier: Modifier = Modifier) {
    val bitmap = remember(path) {
        val f = File(path)
        if (f.exists() && !path.endsWith(".mp4")) {
            BitmapFactory.decodeFile(path)?.asImageBitmap()
        } else null
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = "Media",
            contentScale = ContentScale.Crop,
            modifier = modifier
                .fillMaxWidth()
                .heightIn(max = 240.dp)
                .clip(RoundedCornerShape(8.dp))
        )
    }
}

fun formatTimeShort(tsSeconds: Long): String {
    if (tsSeconds <= 0L) return ""
    val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    return fmt.format(Date(tsSeconds * 1000L))
}

fun generateQrBitmap(content: String, size: Int = 512): Bitmap? {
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

fun normalizePhoneToJid(input: String): String {
    val digits = input.filter { it.isDigit() }
    val normalized = if (digits.startsWith("0")) "62" + digits.drop(1) else digits
    return "$normalized@s.whatsapp.net"
}
