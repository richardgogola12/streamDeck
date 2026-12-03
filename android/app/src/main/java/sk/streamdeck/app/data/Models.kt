package sk.streamdeck.app.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

val AppJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    isLenient = true
}

fun newUid(prefix: String = ""): String = prefix + UUID.randomUUID().toString().replace("-", "").take(16)

/** Akcia odoslaná na Windows (pozri docs/PROTOCOL.md). */
@Serializable
data class DeckAction(
    val type: String,
    val keys: List<String>? = null,
    val text: String? = null,
    val enter: Boolean? = null,
    val path: String? = null,
    val args: String? = null,
    val admin: Boolean? = null,
    val url: String? = null,
    val cmd: String? = null,
    val hidden: Boolean? = null,
    val ms: Int? = null,
    val level: Int? = null,
    val repeat: Int? = null,
) {
    fun describe(): String = when (type) {
        "hotkey" -> "Skratka: " + (keys ?: emptyList()).joinToString("+")
        "text" -> "Text: " + (text ?: "").take(30)
        "launch" -> "Spustiť: " + (path ?: "")
        "url" -> "URL: " + (url ?: "")
        "media" -> "Média: " + mediaLabel(cmd)
        "volume" -> "Hlasitosť: ${level ?: 50}%"
        "shell" -> "Príkaz: " + (cmd ?: "")
        "delay" -> "Pauza ${ms ?: 0} ms"
        "system" -> "Systém: " + systemLabel(cmd)
        "window" -> "Okno: " + windowLabel(cmd)
        "clipboard" -> "Schránka: " + (text ?: "").take(30)
        else -> type
    }

    companion object {
        val TYPES = linkedMapOf(
            "hotkey" to "Klávesová skratka",
            "text" to "Textové makro",
            "launch" to "Spustiť aplikáciu / súbor",
            "url" to "Otvoriť web stránku",
            "media" to "Médiá a hlasitosť",
            "volume" to "Nastaviť hlasitosť",
            "system" to "Systém (zamknúť, spánok...)",
            "window" to "Okná",
            "clipboard" to "Vložiť do schránky",
            "shell" to "Príkaz (cmd)",
            "delay" to "Pauza (multi-akcia)",
        )
        val MEDIA = linkedMapOf(
            "play_pause" to "Play / Pauza", "next" to "Ďalšia skladba", "prev" to "Predošlá skladba",
            "stop" to "Stop", "vol_up" to "Hlasitosť +", "vol_down" to "Hlasitosť −", "mute" to "Stlmiť",
        )
        val SYSTEM = linkedMapOf(
            "lock" to "Zamknúť PC", "sleep" to "Uspať", "shutdown" to "Vypnúť", "restart" to "Reštartovať",
            "logoff" to "Odhlásiť", "screenshot" to "Snímka obrazovky",
        )
        val WINDOW = linkedMapOf(
            "minimize_all" to "Zobraziť plochu", "alt_tab" to "Alt+Tab", "close_active" to "Zavrieť okno",
            "task_manager" to "Správca úloh",
        )
        fun mediaLabel(c: String?) = MEDIA[c] ?: c ?: ""
        fun systemLabel(c: String?) = SYSTEM[c] ?: c ?: ""
        fun windowLabel(c: String?) = WINDOW[c] ?: c ?: ""
    }
}

object ButtonKind {
    const val ACTION = "action"
    const val FOLDER = "folder"
    const val BACK = "back"
    const val NEXT_PAGE = "next_page"
    const val PREV_PAGE = "prev_page"
    const val PROFILE = "profile"
}

@Serializable
data class DeckButton(
    val uid: String = newUid("b"),
    val position: Int = 0,
    val kind: String = ButtonKind.ACTION,
    val label: String? = null,
    @SerialName("label_pos") val labelPos: String = "bottom", // top|middle|bottom|hidden
    @SerialName("font_size") val fontSize: Int = 12,
    @SerialName("text_color") val textColor: String? = null,
    @SerialName("bg_color") val bgColor: String? = null,
    @SerialName("icon_type") val iconType: String? = null, // emoji|material|image
    @SerialName("icon_value") val iconValue: String? = null,
    @SerialName("icon_data") val iconData: String? = null, // base64 PNG
    @SerialName("target_uid") val targetUid: String? = null,
    val actions: List<DeckAction> = emptyList(),
    @SerialName("is_toggle") val isToggle: Boolean = false,
    @SerialName("alt_label") val altLabel: String? = null,
    @SerialName("alt_icon_value") val altIconValue: String? = null,
    @SerialName("alt_bg_color") val altBgColor: String? = null,
    @SerialName("alt_actions") val altActions: List<DeckAction> = emptyList(),
    @SerialName("host_uid") val hostUid: String? = null,
)

@Serializable
data class DeckPage(
    val uid: String = newUid("pg"),
    @SerialName("parent_uid") val parentUid: String? = null,
    val name: String = "Strana",
    @SerialName("is_folder") val isFolder: Boolean = false,
    @SerialName("sort_order") val sortOrder: Int = 0,
    val buttons: List<DeckButton> = emptyList(),
)

@Serializable
data class DeckProfile(
    val uid: String = newUid("p"),
    val name: String = "Hlavný profil",
    val rows: Int = 3,
    val cols: Int = 5,
    @SerialName("sort_order") val sortOrder: Int = 0,
    val revision: Int = 0,
    val pages: List<DeckPage> = listOf(DeckPage(name = "Strana 1")),
    @SerialName("updated_at") val updatedAt: String? = null,
) {
    val rootPages get() = pages.filter { it.parentUid == null && !it.isFolder }.sortedBy { it.sortOrder }
    fun page(uid: String?) = pages.firstOrNull { it.uid == uid }
}

@Serializable
data class User(val id: Int, val email: String, val username: String)

@Serializable
data class HostDevice(
    @SerialName("device_uid") val deviceUid: String,
    val name: String,
    val platform: String,
    @SerialName("udp_secret") val udpSecret: String? = null,
    @SerialName("last_ip") val lastIp: String? = null,
    @SerialName("udp_port") val udpPort: Int? = null,
    @SerialName("app_version") val appVersion: String? = null,
    @SerialName("last_seen_at") val lastSeenAt: String? = null,
)

/** Výchozí profil s ukážkovými tlačidlami. */
fun defaultProfile(): DeckProfile {
    val folderUid = newUid("pg")
    val root = DeckPage(
        name = "Strana 1",
        buttons = listOf(
            DeckButton(position = 0, label = "Play/Pauza", iconType = "material", iconValue = "PlayArrow", bgColor = "#FF1E88E5",
                actions = listOf(DeckAction(type = "media", cmd = "play_pause"))),
            DeckButton(position = 1, label = "Ďalšia", iconType = "material", iconValue = "SkipNext", bgColor = "#FF1E88E5",
                actions = listOf(DeckAction(type = "media", cmd = "next"))),
            DeckButton(position = 2, label = "Hlasitosť +", iconType = "material", iconValue = "VolumeUp", bgColor = "#FF43A047",
                actions = listOf(DeckAction(type = "media", cmd = "vol_up", repeat = 2))),
            DeckButton(position = 3, label = "Hlasitosť −", iconType = "material", iconValue = "VolumeDown", bgColor = "#FF43A047",
                actions = listOf(DeckAction(type = "media", cmd = "vol_down", repeat = 2))),
            DeckButton(position = 4, label = "Stlmiť", iconType = "material", iconValue = "VolumeOff", bgColor = "#FFE53935",
                isToggle = true, altLabel = "Zapnúť zvuk", altIconValue = "VolumeUp", altBgColor = "#FF757575",
                actions = listOf(DeckAction(type = "media", cmd = "mute")),
                altActions = listOf(DeckAction(type = "media", cmd = "mute"))),
            DeckButton(position = 5, label = "Kopírovať", iconType = "material", iconValue = "ContentCopy", bgColor = "#FF5E35B1",
                actions = listOf(DeckAction(type = "hotkey", keys = listOf("CTRL", "C")))),
            DeckButton(position = 6, label = "Vložiť", iconType = "material", iconValue = "ContentPaste", bgColor = "#FF5E35B1",
                actions = listOf(DeckAction(type = "hotkey", keys = listOf("CTRL", "V")))),
            DeckButton(position = 7, label = "Google", iconType = "emoji", iconValue = "🌐", bgColor = "#FF00897B",
                actions = listOf(DeckAction(type = "url", url = "https://www.google.com"))),
            DeckButton(position = 8, label = "Kalkulačka", iconType = "emoji", iconValue = "🧮", bgColor = "#FFF4511E",
                actions = listOf(DeckAction(type = "launch", path = "calc.exe"))),
            DeckButton(position = 9, label = "Zamknúť", iconType = "material", iconValue = "Lock", bgColor = "#FF424242",
                actions = listOf(DeckAction(type = "system", cmd = "lock"))),
            DeckButton(position = 10, kind = ButtonKind.FOLDER, label = "Nástroje", iconType = "material", iconValue = "Folder",
                bgColor = "#FFFFB300", targetUid = folderUid),
        ),
    )
    val folder = DeckPage(
        uid = folderUid, parentUid = root.uid, name = "Nástroje", isFolder = true,
        buttons = listOf(
            DeckButton(position = 0, kind = ButtonKind.BACK, label = "Späť", iconType = "material", iconValue = "ArrowBack", bgColor = "#FF616161"),
            DeckButton(position = 1, label = "Správca úloh", iconType = "material", iconValue = "Memory", bgColor = "#FF3949AB",
                actions = listOf(DeckAction(type = "window", cmd = "task_manager"))),
            DeckButton(position = 2, label = "Plocha", iconType = "material", iconValue = "DesktopWindows", bgColor = "#FF3949AB",
                actions = listOf(DeckAction(type = "window", cmd = "minimize_all"))),
            DeckButton(position = 3, label = "Screenshot", iconType = "material", iconValue = "Screenshot", bgColor = "#FF3949AB",
                actions = listOf(DeckAction(type = "system", cmd = "screenshot"))),
            DeckButton(position = 4, label = "Pozdrav", iconType = "emoji", iconValue = "👋", bgColor = "#FF8E24AA",
                actions = listOf(DeckAction(type = "text", text = "Ahoj, ako sa máš?", enter = false))),
        ),
    )
    return DeckProfile(pages = listOf(root, folder))
}
