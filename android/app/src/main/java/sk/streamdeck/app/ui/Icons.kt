package sk.streamdeck.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import java.io.ByteArrayOutputStream

/** Knižnica vstavaných ikon (Material). */
val MaterialIcons: Map<String, ImageVector> = linkedMapOf(
    "PlayArrow" to Icons.Filled.PlayArrow, "Pause" to Icons.Filled.Pause, "Stop" to Icons.Filled.Stop,
    "SkipNext" to Icons.Filled.SkipNext, "SkipPrevious" to Icons.Filled.SkipPrevious, "VolumeUp" to Icons.AutoMirrored.Filled.VolumeUp,
    "VolumeDown" to Icons.AutoMirrored.Filled.VolumeDown, "VolumeOff" to Icons.AutoMirrored.Filled.VolumeOff, "Mic" to Icons.Filled.Mic,
    "MicOff" to Icons.Filled.MicOff, "Videocam" to Icons.Filled.Videocam, "VideocamOff" to Icons.Filled.VideocamOff,
    "MusicNote" to Icons.Filled.MusicNote, "Headphones" to Icons.Filled.Headphones, "Radio" to Icons.Filled.Radio,
    "Folder" to Icons.Filled.Folder, "FolderOpen" to Icons.Filled.FolderOpen, "ArrowBack" to Icons.AutoMirrored.Filled.ArrowBack,
    "ArrowForward" to Icons.AutoMirrored.Filled.ArrowForward, "Home" to Icons.Filled.Home, "Apps" to Icons.Filled.Apps,
    "ContentCopy" to Icons.Filled.ContentCopy, "ContentPaste" to Icons.Filled.ContentPaste, "ContentCut" to Icons.Filled.ContentCut,
    "Undo" to Icons.Filled.Undo, "Redo" to Icons.Filled.Redo, "Save" to Icons.Filled.Save, "Search" to Icons.Filled.Search,
    "Lock" to Icons.Filled.Lock, "LockOpen" to Icons.Filled.LockOpen, "PowerSettingsNew" to Icons.Filled.PowerSettingsNew,
    "RestartAlt" to Icons.Filled.RestartAlt, "Bedtime" to Icons.Filled.Bedtime, "Logout" to Icons.AutoMirrored.Filled.Logout,
    "Screenshot" to Icons.Filled.Screenshot, "DesktopWindows" to Icons.Filled.DesktopWindows, "Memory" to Icons.Filled.Memory,
    "Terminal" to Icons.Filled.Terminal, "Code" to Icons.Filled.Code, "BugReport" to Icons.Filled.BugReport,
    "Language" to Icons.Filled.Language, "Public" to Icons.Filled.Public, "Email" to Icons.Filled.Email, "Chat" to Icons.Filled.Chat,
    "Send" to Icons.AutoMirrored.Filled.Send, "Call" to Icons.Filled.Call, "Notifications" to Icons.Filled.Notifications,
    "SportsEsports" to Icons.Filled.SportsEsports, "Videogame" to Icons.Filled.VideogameAsset, "LiveTv" to Icons.Filled.LiveTv,
    "FiberManualRecord" to Icons.Filled.FiberManualRecord, "Cast" to Icons.Filled.Cast, "Camera" to Icons.Filled.CameraAlt,
    "Photo" to Icons.Filled.Photo, "Brush" to Icons.Filled.Brush, "Palette" to Icons.Filled.Palette, "Edit" to Icons.Filled.Edit,
    "Lightbulb" to Icons.Filled.Lightbulb, "Bolt" to Icons.Filled.Bolt, "Star" to Icons.Filled.Star, "Favorite" to Icons.Filled.Favorite,
    "ThumbUp" to Icons.Filled.ThumbUp, "Timer" to Icons.Filled.Timer, "Alarm" to Icons.Filled.Alarm, "Calculate" to Icons.Filled.Calculate,
    "Settings" to Icons.Filled.Settings, "Build" to Icons.Filled.Build, "Wifi" to Icons.Filled.Wifi, "Bluetooth" to Icons.Filled.Bluetooth,
    "Print" to Icons.Filled.Print, "Keyboard" to Icons.Filled.Keyboard, "Mouse" to Icons.Filled.Mouse, "Add" to Icons.Filled.Add,
    "Remove" to Icons.Filled.Remove, "Close" to Icons.Filled.Close, "Check" to Icons.Filled.Check, "Refresh" to Icons.Filled.Refresh,
    "Cloud" to Icons.Filled.Cloud, "Download" to Icons.Filled.Download, "Upload" to Icons.Filled.Upload, "ShoppingCart" to Icons.Filled.ShoppingCart,
    "Work" to Icons.Filled.Work, "School" to Icons.Filled.School, "Person" to Icons.Filled.Person, "Group" to Icons.Filled.Group,
)

val EmojiIcons = listOf(
    "🎮", "🎧", "🎤", "🎵", "🎬", "📷", "🔴", "⏺️", "▶️", "⏸️", "⏭️", "⏮️", "🔊", "🔇", "💡", "⚡", "🔥", "⭐", "❤️", "👍",
    "👋", "😀", "😂", "😎", "🤖", "👾", "🚀", "🌐", "💻", "🖥️", "⌨️", "🖱️", "🖨️", "📁", "📂", "📝", "📋", "✂️", "🔒", "🔓",
    "⚙️", "🛠️", "🧮", "📅", "⏰", "⏱️", "📧", "💬", "📞", "🔔", "🏠", "🛒", "💰", "📈", "🎯", "🏆", "🍕", "☕", "🌙", "☀️",
    "✅", "❌", "⚠️", "❓", "➕", "➖", "🔁", "🔀", "⬆️", "⬇️", "⬅️", "➡️",
)

val ColorPalette = listOf(
    "#FF000000", "#FF424242", "#FF616161", "#FF9E9E9E", "#FFFFFFFF",
    "#FFE53935", "#FFD81B60", "#FF8E24AA", "#FF5E35B1", "#FF3949AB",
    "#FF1E88E5", "#FF039BE5", "#FF00ACC1", "#FF00897B", "#FF43A047",
    "#FF7CB342", "#FFC0CA33", "#FFFDD835", "#FFFFB300", "#FFFB8C00",
    "#FFF4511E", "#FF6D4C41", "#FF546E7A", "#FF1A237E", "#FF004D40",
)

fun parseColor(hex: String?, fallback: Color): Color {
    if (hex.isNullOrBlank()) return fallback
    return runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(fallback)
}

fun Color.toHex(): String = String.format("#%08X", android.graphics.Color.argb(
    (alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt()))

/** Kontrastná farba textu podľa pozadia. */
fun contentColorFor(bg: Color): Color {
    val l = 0.299 * bg.red + 0.587 * bg.green + 0.114 * bg.blue
    return if (l > 0.6) Color.Black else Color.White
}

private val bitmapCache = HashMap<Int, Bitmap?>()

fun decodeIcon(b64: String?): Bitmap? {
    if (b64.isNullOrEmpty()) return null
    val key = b64.hashCode()
    return bitmapCache.getOrPut(key) {
        runCatching { Base64.decode(b64, Base64.DEFAULT).let { BitmapFactory.decodeByteArray(it, 0, it.size) } }.getOrNull()
    }
}

/** Zmenší obrázok na 144x144 a zakóduje do base64 PNG. */
fun encodeIcon(bmp: Bitmap): String {
    val size = 144
    val side = minOf(bmp.width, bmp.height)
    val cropped = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
    val scaled = Bitmap.createScaledBitmap(cropped, size, size, true)
    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
    return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
}
