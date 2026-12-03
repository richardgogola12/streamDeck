package sk.streamdeck.app.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import sk.streamdeck.app.UiState
import sk.streamdeck.app.data.ButtonKind
import sk.streamdeck.app.data.DeckAction
import sk.streamdeck.app.data.DeckButton

private val KINDS = linkedMapOf(
    ButtonKind.ACTION to "Akcia",
    ButtonKind.FOLDER to "Zložka",
    ButtonKind.BACK to "Späť",
    ButtonKind.NEXT_PAGE to "Ďalšia strana",
    ButtonKind.PREV_PAGE to "Predošlá strana",
    ButtonKind.PROFILE to "Prepnúť profil",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ButtonEditor(
    state: UiState,
    initial: DeckButton,
    isNew: Boolean,
    onSave: (DeckButton) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var b by remember { mutableStateOf(initial) }
    var editAction by remember { mutableStateOf<Pair<Boolean, Int>?>(null) } // (alt, index; -1 = nová)
    var iconPicker by remember { mutableStateOf<Boolean?>(null) } // alt?
    var colorPicker by remember { mutableStateOf<String?>(null) } // "bg" | "text" | "alt_bg"

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(if (isNew) "Nové tlačidlo" else "Upraviť tlačidlo") },
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "Zavrieť") } },
                    actions = {
                        if (!isNew) IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "Zmazať") }
                        TextButton(onClick = { onSave(b) }) { Text("Uložiť", fontWeight = FontWeight.Bold) }
                    },
                )
            },
        ) { pad ->
            Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                // náhľad
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    Box(Modifier.size(110.dp).clip(RoundedCornerShape(18.dp))
                        .background(parseColor(b.bgColor, MaterialTheme.colorScheme.surfaceVariant))) {
                        ButtonFace(b, false, 110.dp)
                    }
                    if (b.isToggle) {
                        Spacer(Modifier.width(16.dp))
                        Box(Modifier.size(110.dp).clip(RoundedCornerShape(18.dp))
                            .background(parseColor(b.altBgColor ?: b.bgColor, MaterialTheme.colorScheme.surfaceVariant))) {
                            ButtonFace(b, true, 110.dp)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))

                Section("Typ tlačidla")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    KINDS.forEach { (k, label) ->
                        FilterChip(selected = b.kind == k, onClick = {
                            b = b.copy(kind = k, targetUid = if (k == b.kind) b.targetUid else null)
                            if (b.label.isNullOrBlank()) {
                                when (k) {
                                    ButtonKind.BACK -> b = b.copy(label = "Späť", iconType = "material", iconValue = "ArrowBack")
                                    ButtonKind.NEXT_PAGE -> b = b.copy(label = "Ďalej", iconType = "material", iconValue = "ArrowForward")
                                    ButtonKind.PREV_PAGE -> b = b.copy(label = "Predošlá", iconType = "material", iconValue = "ArrowBack")
                                    ButtonKind.FOLDER -> b = b.copy(label = "Zložka", iconType = "material", iconValue = "Folder")
                                }
                            }
                        }, label = { Text(label) })
                    }
                }
                if (b.kind == ButtonKind.PROFILE) {
                    Spacer(Modifier.height(8.dp))
                    Dropdown("Profil", state.profiles.associate { it.uid to it.name }, b.targetUid) { b = b.copy(targetUid = it) }
                }

                Section("Popis")
                OutlinedTextField(b.label ?: "", { b = b.copy(label = it) }, label = { Text("Text tlačidla") }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Pozícia: ")
                    listOf("top" to "Hore", "middle" to "Stred", "bottom" to "Dole", "hidden" to "Skryť").forEach { (v, l) ->
                        FilterChip(selected = b.labelPos == v, onClick = { b = b.copy(labelPos = v) }, label = { Text(l, fontSize = 12.sp) },
                            modifier = Modifier.padding(end = 4.dp))
                    }
                }
                Text("Veľkosť písma: ${b.fontSize}")
                Slider(b.fontSize.toFloat(), { b = b.copy(fontSize = it.toInt()) }, valueRange = 8f..24f)

                Section("Vzhľad")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ColorButton("Pozadie", b.bgColor) { colorPicker = "bg" }
                    ColorButton("Text", b.textColor) { colorPicker = "text" }
                    OutlinedButton(onClick = { iconPicker = false }) { Icon(Icons.Filled.Image, null); Text(" Ikona") }
                }
                if (b.iconType != null) {
                    TextButton(onClick = { b = b.copy(iconType = null, iconValue = null, iconData = null) }) { Text("Odstrániť ikonu") }
                }

                if (b.kind == ButtonKind.ACTION) {
                    Section("Akcie (multi-akcia sa vykoná postupne)")
                    ActionList(b.actions, onEdit = { editAction = false to it }, onRemove = { i ->
                        b = b.copy(actions = b.actions.filterIndexed { idx, _ -> idx != i })
                    }, onMove = { i, d -> b = b.copy(actions = b.actions.move(i, d)) })
                    OutlinedButton(onClick = { editAction = false to -1 }) { Icon(Icons.Filled.Add, null); Text(" Pridať akciu") }

                    Section("Prepínač (dva stavy)")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(b.isToggle, { b = b.copy(isToggle = it) })
                        Spacer(Modifier.width(8.dp))
                        Text("Tlačidlo strieda dva stavy (napr. mikrofón zap/vyp)")
                    }
                    if (b.isToggle) {
                        OutlinedTextField(b.altLabel ?: "", { b = b.copy(altLabel = it) }, label = { Text("Text v 2. stave") }, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ColorButton("Pozadie 2", b.altBgColor) { colorPicker = "alt_bg" }
                            OutlinedButton(onClick = { iconPicker = true }) { Icon(Icons.Filled.Image, null); Text(" Ikona 2") }
                        }
                        Text("Akcie v 2. stave", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                        ActionList(b.altActions, onEdit = { editAction = true to it }, onRemove = { i ->
                            b = b.copy(altActions = b.altActions.filterIndexed { idx, _ -> idx != i })
                        }, onMove = { i, d -> b = b.copy(altActions = b.altActions.move(i, d)) })
                        OutlinedButton(onClick = { editAction = true to -1 }) { Icon(Icons.Filled.Add, null); Text(" Pridať akciu") }
                    }

                    if (state.hosts.size > 1) {
                        Section("Cieľový PC")
                        Dropdown("PC", mapOf("" to "Aktívny PC") + state.hosts.associate { it.deviceUid to it.name }, b.hostUid ?: "") {
                            b = b.copy(hostUid = it.ifEmpty { null })
                        }
                    }
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }

    editAction?.let { (alt, idx) ->
        val list = if (alt) b.altActions else b.actions
        ActionEditorDialog(
            initial = list.getOrNull(idx),
            onDismiss = { editAction = null },
            onSave = { a ->
                val newList = if (idx >= 0) list.toMutableList().also { it[idx] = a } else list + a
                b = if (alt) b.copy(altActions = newList) else b.copy(actions = newList)
                if (!alt && b.label.isNullOrBlank()) b = b.copy(label = a.describe().substringAfter(": ").take(14))
                editAction = null
            },
        )
    }

    iconPicker?.let { alt ->
        IconPickerDialog(
            onDismiss = { iconPicker = null },
            onPick = { type, value, data ->
                b = if (alt) b.copy(altIconValue = value) else b.copy(iconType = type, iconValue = value, iconData = data)
                if (alt && b.iconType == null) b = b.copy(iconType = type)
                iconPicker = null
            },
            allowImage = !alt,
        )
    }

    colorPicker?.let { which ->
        ColorPickerDialog(
            current = when (which) { "bg" -> b.bgColor; "text" -> b.textColor; else -> b.altBgColor },
            onDismiss = { colorPicker = null },
            onPick = { c ->
                b = when (which) { "bg" -> b.copy(bgColor = c); "text" -> b.copy(textColor = c); else -> b.copy(altBgColor = c) }
                colorPicker = null
            },
        )
    }
}

private fun <T> List<T>.move(i: Int, d: Int): List<T> {
    val j = i + d
    if (j !in indices) return this
    return toMutableList().also { val t = it[i]; it[i] = it[j]; it[j] = t }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
}

@Composable
private fun ColorButton(label: String, hex: String?, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick) {
        Box(Modifier.size(18.dp).clip(CircleShape).background(parseColor(hex, MaterialTheme.colorScheme.surfaceVariant))
            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
        Text(" $label")
    }
}

@Composable
private fun ActionList(actions: List<DeckAction>, onEdit: (Int) -> Unit, onRemove: (Int) -> Unit, onMove: (Int, Int) -> Unit) {
    if (actions.isEmpty()) {
        Text("Žiadne akcie", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
    }
    actions.forEachIndexed { i, a ->
        Card(Modifier.fillMaxWidth().padding(bottom = 6.dp).clickable { onEdit(i) }) {
            Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}.", fontWeight = FontWeight.Bold)
                Text(a.describe(), Modifier.weight(1f).padding(horizontal = 8.dp), maxLines = 2)
                IconButton(onClick = { onMove(i, -1) }, enabled = i > 0) { Icon(Icons.Filled.KeyboardArrowUp, "Hore") }
                IconButton(onClick = { onMove(i, 1) }, enabled = i < actions.size - 1) { Icon(Icons.Filled.KeyboardArrowDown, "Dole") }
                IconButton(onClick = { onRemove(i) }) { Icon(Icons.Filled.Close, "Odstrániť") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Dropdown(label: String, options: Map<String, String>, selected: String?, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }) {
        OutlinedTextField(
            options[selected] ?: "", {}, readOnly = true, label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
        )
        ExposedDropdownMenu(open, { open = false }) {
            options.forEach { (k, v) -> DropdownMenuItem(text = { Text(v) }, onClick = { onSelect(k); open = false }) }
        }
    }
}

private val MODIFIERS = listOf("CTRL", "SHIFT", "ALT", "WIN")
private val COMMON_KEYS = listOf(
    "A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L", "M", "N", "O", "P", "Q", "R", "S", "T", "U", "V", "W", "X", "Y", "Z",
    "0", "1", "2", "3", "4", "5", "6", "7", "8", "9",
    "F1", "F2", "F3", "F4", "F5", "F6", "F7", "F8", "F9", "F10", "F11", "F12", "F13", "F14", "F15", "F16", "F17", "F18", "F19", "F20", "F21", "F22", "F23", "F24",
    "ENTER", "ESC", "TAB", "SPACE", "BACKSPACE", "DELETE", "INSERT", "HOME", "END", "PAGEUP", "PAGEDOWN",
    "UP", "DOWN", "LEFT", "RIGHT", "PRINTSCREEN", "PAUSE", "CAPSLOCK", "NUMLOCK", "PLUS", "MINUS", "COMMA", "PERIOD",
    "NUM0", "NUM1", "NUM2", "NUM3", "NUM4", "NUM5", "NUM6", "NUM7", "NUM8", "NUM9",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActionEditorDialog(initial: DeckAction?, onDismiss: () -> Unit, onSave: (DeckAction) -> Unit) {
    var type by remember { mutableStateOf(initial?.type ?: "hotkey") }
    var mods by remember { mutableStateOf(initial?.keys?.filter { it in MODIFIERS }?.toSet() ?: emptySet()) }
    var key by remember { mutableStateOf(initial?.keys?.lastOrNull { it !in MODIFIERS } ?: "") }
    var text by remember { mutableStateOf(initial?.text ?: "") }
    var enter by remember { mutableStateOf(initial?.enter ?: false) }
    var path by remember { mutableStateOf(initial?.path ?: "") }
    var args by remember { mutableStateOf(initial?.args ?: "") }
    var admin by remember { mutableStateOf(initial?.admin ?: false) }
    var url by remember { mutableStateOf(initial?.url ?: "https://") }
    var cmd by remember { mutableStateOf(initial?.cmd ?: "") }
    var hidden by remember { mutableStateOf(initial?.hidden ?: true) }
    var ms by remember { mutableIntStateOf(initial?.ms ?: 200) }
    var level by remember { mutableIntStateOf(initial?.level ?: 50) }
    var repeat by remember { mutableIntStateOf(initial?.repeat ?: 1) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Akcia") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Dropdown("Typ akcie", DeckAction.TYPES, type) {
                    type = it
                    cmd = when (it) {
                        "media" -> "play_pause"; "system" -> "lock"; "window" -> "minimize_all"; else -> ""
                    }
                }
                Spacer(Modifier.height(12.dp))
                when (type) {
                    "hotkey" -> {
                        Text("Modifikátory")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MODIFIERS.forEach { m ->
                                FilterChip(selected = m in mods, onClick = { mods = if (m in mods) mods - m else mods + m }, label = { Text(m) })
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Dropdown("Kláves", COMMON_KEYS.associateWith { it }, key) { key = it }
                        Spacer(Modifier.height(8.dp))
                        Text("Skratka: " + (MODIFIERS.filter { it in mods } + listOf(key).filter { it.isNotEmpty() }).joinToString(" + "),
                            fontWeight = FontWeight.Bold)
                    }
                    "text", "clipboard" -> {
                        OutlinedTextField(text, { text = it }, label = { Text("Text") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                        if (type == "text") Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(enter, { enter = it }); Text("Na konci stlačiť Enter")
                        }
                    }
                    "launch" -> {
                        OutlinedTextField(path, { path = it }, label = { Text("Cesta (napr. C:\\Program Files\\...\\app.exe)") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(args, { args = it }, label = { Text("Parametre (voliteľné)") }, modifier = Modifier.fillMaxWidth())
                        Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(admin, { admin = it }); Text("Spustiť ako správca") }
                        Text("Tip: notepad.exe, calc.exe, spotify:, steam://run/730", style = MaterialTheme.typography.bodySmall)
                    }
                    "url" -> OutlinedTextField(url, { url = it }, label = { Text("URL adresa") }, modifier = Modifier.fillMaxWidth())
                    "media" -> {
                        Dropdown("Príkaz", DeckAction.MEDIA, cmd) { cmd = it }
                        if (cmd == "vol_up" || cmd == "vol_down") {
                            Text("Opakovať: ${repeat}× (1 krok = 2 %)")
                            Slider(repeat.toFloat(), { repeat = it.toInt() }, valueRange = 1f..25f)
                        }
                    }
                    "volume" -> {
                        Text("Hlasitosť: $level %")
                        Slider(level.toFloat(), { level = it.toInt() }, valueRange = 0f..100f)
                    }
                    "system" -> Dropdown("Príkaz", DeckAction.SYSTEM, cmd) { cmd = it }
                    "window" -> Dropdown("Príkaz", DeckAction.WINDOW, cmd) { cmd = it }
                    "shell" -> {
                        OutlinedTextField(cmd, { cmd = it }, label = { Text("Príkaz pre cmd.exe") }, modifier = Modifier.fillMaxWidth())
                        Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(hidden, { hidden = it }); Text("Skryté okno") }
                    }
                    "delay" -> {
                        Text("Pauza: $ms ms")
                        Slider(ms.toFloat(), { ms = it.toInt() }, valueRange = 0f..5000f)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val a = when (type) {
                    "hotkey" -> DeckAction(type, keys = MODIFIERS.filter { it in mods } + listOf(key).filter { it.isNotEmpty() })
                    "text" -> DeckAction(type, text = text, enter = enter)
                    "clipboard" -> DeckAction(type, text = text)
                    "launch" -> DeckAction(type, path = path.trim(), args = args.ifBlank { null }, admin = admin.takeIf { it })
                    "url" -> DeckAction(type, url = url.trim())
                    "media" -> DeckAction(type, cmd = cmd, repeat = repeat.takeIf { cmd == "vol_up" || cmd == "vol_down" })
                    "volume" -> DeckAction(type, level = level)
                    "shell" -> DeckAction(type, cmd = cmd, hidden = hidden)
                    "delay" -> DeckAction(type, ms = ms)
                    else -> DeckAction(type, cmd = cmd)
                }
                onSave(a)
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušiť") } },
    )
}

@Composable
fun IconPickerDialog(onDismiss: () -> Unit, onPick: (type: String, value: String?, data: String?) -> Unit, allowImage: Boolean) {
    var tab by remember { mutableIntStateOf(0) }
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val bmp = runCatching { ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
            if (bmp != null) onPick("image", null, encodeIcon(bmp))
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Vyber ikonu") },
        text = {
            Column(Modifier.height(420.dp)) {
                TabRow(tab) {
                    Tab(tab == 0, { tab = 0 }, text = { Text("Ikony") })
                    Tab(tab == 1, { tab = 1 }, text = { Text("Emoji") })
                    if (allowImage) Tab(tab == 2, { tab = 2 }, text = { Text("Obrázok") })
                }
                Spacer(Modifier.height(8.dp))
                when (tab) {
                    0 -> LazyVerticalGrid(GridCells.Adaptive(52.dp)) {
                        items(MaterialIcons.entries.toList()) { (name, icon) ->
                            Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).clickable { onPick("material", name, null) },
                                contentAlignment = Alignment.Center) { Icon(icon, name, Modifier.size(30.dp)) }
                        }
                    }
                    1 -> LazyVerticalGrid(GridCells.Adaptive(52.dp)) {
                        items(EmojiIcons) { e ->
                            Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).clickable { onPick("emoji", e, null) },
                                contentAlignment = Alignment.Center) { Text(e, fontSize = 28.sp) }
                        }
                    }
                    else -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Vyber vlastný obrázok z galérie. Oreže sa na štvorec 144×144 px.")
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = { launcher.launch("image/*") }) { Icon(Icons.Filled.Photo, null); Text(" Galéria") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Zavrieť") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorPickerDialog(current: String?, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    var hex by remember { mutableStateOf(current ?: "#FF1E88E5") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Farba") },
        text = {
            Column {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ColorPalette.forEach { c ->
                        Box(Modifier.size(40.dp).clip(CircleShape).background(parseColor(c, MaterialTheme.colorScheme.surface))
                            .border(if (c.equals(hex, true)) 3.dp else 1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                            .clickable { hex = c })
                    }
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(hex, { hex = it }, label = { Text("HEX (#AARRGGBB alebo #RRGGBB)") }, singleLine = true)
            }
        },
        confirmButton = { TextButton(onClick = { onPick(hex.trim().ifBlank { null }) }) { Text("OK") } },
        dismissButton = {
            Row {
                TextButton(onClick = { onPick(null) }) { Text("Predvolená") }
                TextButton(onClick = onDismiss) { Text("Zrušiť") }
            }
        },
    )
}
