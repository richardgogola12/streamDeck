package sk.streamdeck.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sk.streamdeck.app.HostStatus
import sk.streamdeck.app.MainViewModel
import sk.streamdeck.app.UiState
import sk.streamdeck.app.data.ButtonKind
import sk.streamdeck.app.data.DeckButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeckScreen(
    vm: MainViewModel,
    state: UiState,
    onSettings: () -> Unit,
    onHosts: () -> Unit,
    onEditButton: (pageUid: String, position: Int, button: DeckButton?) -> Unit,
) {
    val profile = state.activeProfile ?: return
    val page = state.currentPage ?: return
    var profileMenu by remember { mutableStateOf(false) }
    var profileDialog by remember { mutableStateOf<String?>(null) } // "new" alebo uid
    var renamePage by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf<Int?>(null) }
    val haptic = LocalHapticFeedback.current

    LaunchedEffect(state.editMode) { if (!state.editMode) moving = null }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (state.pageStack.size > 1) IconButton(onClick = vm::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Späť") }
                },
                title = {
                    Box {
                        Row(Modifier.clip(RoundedCornerShape(8.dp)).combinedClickableCompat { profileMenu = true }.padding(4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text(profile.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                                Text(page.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.Filled.ArrowDropDown, null)
                        }
                        DropdownMenu(profileMenu, { profileMenu = false }) {
                            state.profiles.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text(p.name) },
                                    leadingIcon = { if (p.uid == profile.uid) Icon(Icons.Filled.Check, null) },
                                    onClick = { vm.selectProfile(p.uid); profileMenu = false },
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text("Nový profil") }, leadingIcon = { Icon(Icons.Filled.Add, null) },
                                onClick = { profileDialog = "new"; profileMenu = false })
                            DropdownMenuItem(text = { Text("Upraviť profil") }, leadingIcon = { Icon(Icons.Filled.Edit, null) },
                                onClick = { profileDialog = profile.uid; profileMenu = false })
                            DropdownMenuItem(text = { Text("Duplikovať profil") }, leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                                onClick = { vm.duplicateProfile(profile.uid); profileMenu = false })
                        }
                    }
                },
                actions = {
                    HostChip(state, onHosts)
                    if (state.syncing) CircularProgressIndicator(Modifier.size(18.dp).padding(end = 4.dp), strokeWidth = 2.dp)
                    if (!state.editMode) IconButton(onClick = { vm.setDisplayMode(true) }) { Icon(Icons.Filled.Fullscreen, "Režim zobrazenia") }
                    IconButton(onClick = vm::toggleEdit) {
                        Icon(if (state.editMode) Icons.Filled.Done else Icons.Filled.Edit, if (state.editMode) "Hotovo" else "Upraviť")
                    }
                    IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, "Nastavenia") }
                },
            )
        },
        bottomBar = {
            if (state.editMode) {
                BottomAppBar {
                    TextButton(onClick = vm::addPage) { Icon(Icons.Filled.Add, null); Text(" Strana") }
                    TextButton(onClick = { renamePage = true }) { Icon(Icons.Filled.DriveFileRenameOutline, null); Text(" Premenovať") }
                    TextButton(onClick = { vm.deletePage(page.uid) }) { Icon(Icons.Filled.Delete, null); Text(" Zmazať") }
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            state.update?.let { up ->
                UpdateBanner(up.versionName, state.updateProgress, onInstall = vm::installUpdate, onSkip = vm::skipUpdate)
            }
            if (state.editMode) {
                Text(
                    if (moving != null) "Ťukni na miesto, kam presunúť tlačidlo" else "Ťukni na tlačidlo pre úpravu, podrž pre presun",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), textAlign = TextAlign.Center,
                )
            }
            val roots = profile.rootPages
            if (roots.size > 1 && page.parentUid == null) {
                LazyRow(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(roots) { i, pg ->
                        FilterChip(selected = pg.uid == page.uid, onClick = { vm.goToRootPage(i) }, label = { Text(pg.name) })
                    }
                }
            }

            BoxWithConstraints(
                Modifier.weight(1f).fillMaxWidth().padding(8.dp).pointerInput(page.uid, state.editMode) {
                    var total = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = {
                            if (page.parentUid == null) {
                                if (total < -120) vm.nextPage() else if (total > 120) vm.prevPage()
                            }
                        },
                    ) { _, d -> total += d }
                },
                contentAlignment = Alignment.Center,
            ) {
                val gap = 8.dp
                val cell: Dp = minOf((maxWidth - gap * (profile.cols - 1)) / profile.cols, (maxHeight - gap * (profile.rows - 1)) / profile.rows)
                Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                    for (r in 0 until profile.rows) {
                        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                            for (c in 0 until profile.cols) {
                                val pos = r * profile.cols + c
                                val btn = page.buttons.firstOrNull { it.position == pos }
                                Box(Modifier.size(cell)) {
                                    DeckKey(
                                        button = btn,
                                        toggled = btn != null && state.toggles[btn.uid] == true,
                                        pressedState = btn?.let { state.pressed[it.uid] },
                                        isPending = btn != null && state.pressed.containsKey(btn.uid),
                                        editMode = state.editMode,
                                        selected = moving == pos,
                                        size = cell,
                                        onClick = {
                                            when {
                                                state.editMode && moving != null -> { vm.moveButton(page.uid, moving!!, pos); moving = null }
                                                state.editMode -> onEditButton(page.uid, pos, btn)
                                                btn != null -> {
                                                    if (vm.prefs.haptics) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    vm.press(btn)
                                                }
                                            }
                                        },
                                        onLongClick = {
                                            if (btn != null) {
                                                if (!state.editMode) vm.toggleEdit()
                                                moving = pos
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    profileDialog?.let { which ->
        val existing = state.profiles.firstOrNull { it.uid == which }
        ProfileDialog(
            title = if (existing == null) "Nový profil" else "Upraviť profil",
            name = existing?.name ?: "Profil ${state.profiles.size + 1}",
            rows = existing?.rows ?: 3, cols = existing?.cols ?: 5,
            canDelete = existing != null && state.profiles.size > 1,
            onDelete = { vm.deleteProfile(which); profileDialog = null },
            onDismiss = { profileDialog = null },
            onSave = { n, r, c ->
                if (existing == null) vm.addProfile(n, r, c) else vm.editProfile(which, n, r, c)
                profileDialog = null
            },
        )
    }

    if (renamePage) {
        var name by remember { mutableStateOf(page.name) }
        AlertDialog(
            onDismissRequest = { renamePage = false },
            title = { Text("Názov strany") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.renamePage(page.uid, name.ifBlank { page.name }); renamePage = false }) { Text("Uložiť") } },
            dismissButton = { TextButton(onClick = { renamePage = false }) { Text("Zrušiť") } },
        )
    }
}

@Composable
private fun HostChip(state: UiState, onClick: () -> Unit) {
    val host = state.activeHost
    val color = when (state.hostStatus) {
        HostStatus.ONLINE -> Color(0xFF43A047)
        HostStatus.OFFLINE -> Color(0xFFE53935)
        HostStatus.UNKNOWN -> if (host != null && state.discovered.containsKey(host.deviceUid)) Color(0xFF43A047) else Color(0xFF9E9E9E)
    }
    AssistChip(
        onClick = onClick,
        label = { Text(host?.name ?: "Žiadny PC", maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 90.dp)) },
        leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(color)) },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DeckKey(
    button: DeckButton?,
    toggled: Boolean,
    pressedState: Boolean?,
    isPending: Boolean,
    editMode: Boolean,
    selected: Boolean,
    size: Dp,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val shape = RoundedCornerShape(size * 0.16f)
    val baseBg = parseColor(if (toggled) button?.altBgColor ?: button?.bgColor else button?.bgColor, MaterialTheme.colorScheme.surfaceVariant)
    val flash = when {
        !isPending -> baseBg
        pressedState == true -> Color(0xFF2E7D32)
        pressedState == false -> Color(0xFFC62828)
        else -> baseBg
    }
    val bg by animateColorAsState(if (button == null) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f) else flash, label = "bg")
    val scale by animateFloatAsState(if (isPending && pressedState == null) 0.92f else 1f, label = "scale")

    Box(
        Modifier.fillMaxSize().scale(scale).clip(shape).background(bg)
            .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .then(if (editMode && button != null) Modifier.border(1.dp, MaterialTheme.colorScheme.outline, shape) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center,
    ) {
        if (button == null) {
            if (editMode) Icon(Icons.Filled.Add, "Pridať", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Box
        }
        ButtonFace(button, toggled, size)
        if (button.kind == ButtonKind.FOLDER) {
            Icon(Icons.Filled.Folder, null, Modifier.align(Alignment.TopEnd).padding(4.dp).size(size * 0.14f),
                tint = contentColorFor(bg).copy(alpha = 0.7f))
        }
        if (button.actions.size > 1) {
            Text("×${button.actions.size}", Modifier.align(Alignment.TopStart).padding(4.dp), fontSize = 9.sp,
                color = contentColorFor(bg).copy(alpha = 0.7f))
        }
    }
}

@Composable
fun ButtonFace(button: DeckButton, toggled: Boolean, size: Dp) {
    val bg = parseColor(if (toggled) button.altBgColor ?: button.bgColor else button.bgColor, MaterialTheme.colorScheme.surfaceVariant)
    val fg = parseColor(button.textColor, contentColorFor(bg))
    val label = if (toggled && !button.altLabel.isNullOrBlank()) button.altLabel else button.label
    val iconValue = if (toggled && !button.altIconValue.isNullOrBlank()) button.altIconValue else button.iconValue
    val showLabel = !label.isNullOrBlank() && button.labelPos != "hidden"
    val iconSize = if (showLabel) size * 0.48f else size * 0.62f

    Box(Modifier.fillMaxSize().padding(4.dp)) {
        val iconAlign = when {
            !showLabel || button.labelPos == "middle" -> Alignment.Center
            button.labelPos == "top" -> Alignment.BottomCenter
            else -> Alignment.TopCenter
        }
        Box(Modifier.align(iconAlign).padding(top = if (iconAlign == Alignment.TopCenter) size * 0.08f else 0.dp,
            bottom = if (iconAlign == Alignment.BottomCenter) size * 0.08f else 0.dp)) {
            when (button.iconType) {
                "image" -> decodeIcon(button.iconData)?.let {
                    Image(it.asImageBitmap(), null, Modifier.size(if (showLabel) iconSize else size * 0.9f).clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Crop)
                }
                "emoji" -> Text(iconValue ?: "", fontSize = (iconSize.value * 0.7f).sp)
                "material" -> MaterialIcons[iconValue]?.let { Icon(it, null, Modifier.size(iconSize), tint = fg) }
                else -> {}
            }
        }
        if (showLabel) {
            val align = when (button.labelPos) {
                "top" -> Alignment.TopCenter
                "middle" -> Alignment.Center
                else -> Alignment.BottomCenter
            }
            Text(
                label ?: "", Modifier.align(align).fillMaxWidth(), color = fg, fontSize = button.fontSize.sp,
                fontWeight = if (button.labelPos == "middle") FontWeight.Bold else FontWeight.Medium,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                lineHeight = (button.fontSize + 2).sp,
            )
        }
    }
}

@Composable
private fun UpdateBanner(version: String, progress: Int?, onInstall: () -> Unit, onSkip: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.SystemUpdate, null)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text("Nová verzia $version", fontWeight = FontWeight.Bold)
                if (progress != null) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            }
            if (progress == null) {
                TextButton(onClick = onSkip) { Text("Neskôr") }
                Button(onClick = onInstall) { Text("Aktualizovať") }
            }
        }
    }
}

@Composable
fun ProfileDialog(
    title: String, name: String, rows: Int, cols: Int, canDelete: Boolean,
    onDelete: () -> Unit, onDismiss: () -> Unit, onSave: (String, Int, Int) -> Unit,
) {
    var n by remember { mutableStateOf(name) }
    var r by remember { mutableIntStateOf(rows) }
    var c by remember { mutableIntStateOf(cols) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(n, { n = it }, label = { Text("Názov") }, singleLine = true)
                Spacer(Modifier.height(12.dp))
                Text("Riadky: $r")
                Slider(r.toFloat(), { r = it.toInt() }, valueRange = 1f..8f, steps = 6)
                Text("Stĺpce: $c")
                Slider(c.toFloat(), { c = it.toInt() }, valueRange = 1f..8f, steps = 6)
                Text("Predvoľby:", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("Mini 2×3" to (2 to 3), "Štandard 3×5" to (3 to 5), "XL 4×8" to (4 to 8)).forEach { (label, rc) ->
                        AssistChip(onClick = { r = rc.first; c = rc.second }, label = { Text(label, fontSize = 11.sp) })
                    }
                }
                if (canDelete) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = onDelete, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                        Icon(Icons.Filled.Delete, null); Text(" Zmazať profil")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(n.ifBlank { "Profil" }, r, c) }) { Text("Uložiť") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušiť") } },
    )
}

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.combinedClickableCompat(onClick: () -> Unit): Modifier = this.combinedClickable(onClick = onClick)
