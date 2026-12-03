package sk.streamdeck.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import sk.streamdeck.app.MainViewModel
import sk.streamdeck.app.UiState

private const val EXIT_TAPS = 5
private const val EXIT_WINDOW_MS = 3000L

/**
 * Režim zobrazenia: len tlačidlá cez celú obrazovku, bez lišty a systémových panelov.
 * Tlačidlo Späť nezatvorí aplikáciu (iba vráti zo zložky).
 * Ukončenie: 5× rýchlo ťuknúť do pravého horného rohu a potvrdiť.
 */
@Composable
fun DisplayModeScreen(vm: MainViewModel, state: UiState) {
    val profile = state.activeProfile ?: return
    val page = state.currentPage ?: return
    val haptic = LocalHapticFeedback.current
    var taps by remember { mutableStateOf(listOf<Long>()) }
    var exitDialog by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf(true) }

    // Späť: len navigácia v zložkách, aplikácia sa nezatvorí
    BackHandler(enabled = true) { if (state.pageStack.size > 1) vm.back() }
    LaunchedEffect(Unit) { delay(4000); hint = false }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Box(
            Modifier.fillMaxSize().padding(4.dp).pointerInput(page.uid) {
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
        ) {
            val gap = 4.dp
            if (state.displayFill) {
                // tlačidlá vyplnia celú plochu
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                    for (r in 0 until profile.rows) {
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                            for (c in 0 until profile.cols) {
                                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                                    Cell(vm, state, r * profile.cols + c, minOf(maxWidth, maxHeight), haptic)
                                }
                            }
                        }
                    }
                }
            } else {
                // štvorcové tlačidlá, čo najväčšie
                BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val cell = minOf((maxWidth - gap * (profile.cols - 1)) / profile.cols, (maxHeight - gap * (profile.rows - 1)) / profile.rows)
                    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                        for (r in 0 until profile.rows) {
                            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                                for (c in 0 until profile.cols) {
                                    Box(Modifier.size(cell)) { Cell(vm, state, r * profile.cols + c, cell, haptic) }
                                }
                            }
                        }
                    }
                }
            }
        }

        // skrytá zóna na ukončenie (pravý horný roh)
        Box(
            Modifier.align(Alignment.TopEnd).size(56.dp).clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null,
            ) {
                val now = System.currentTimeMillis()
                taps = (taps + now).filter { now - it < EXIT_WINDOW_MS }
                if (taps.size >= EXIT_TAPS) {
                    taps = emptyList()
                    exitDialog = true
                }
            },
        )

        if (hint) {
            Text(
                "Režim zobrazenia · na ukončenie ťukni ${EXIT_TAPS}× do pravého horného rohu",
                Modifier.align(Alignment.BottomCenter).padding(16.dp).clip(RoundedCornerShape(12.dp))
                    .background(Color(0xCC000000)).padding(horizontal = 14.dp, vertical = 8.dp),
                color = Color.White, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
            )
        }
    }

    if (exitDialog) {
        AlertDialog(
            onDismissRequest = { exitDialog = false },
            title = { Text("Ukončiť režim zobrazenia?") },
            text = { Text("Zobrazí sa horná lišta, úpravy a nastavenia.") },
            confirmButton = { TextButton(onClick = { exitDialog = false; vm.setDisplayMode(false) }) { Text("Ukončiť") } },
            dismissButton = { TextButton(onClick = { exitDialog = false }) { Text("Zostať") } },
        )
    }
}

@Composable
private fun Cell(vm: MainViewModel, state: UiState, pos: Int, size: androidx.compose.ui.unit.Dp,
                 haptic: androidx.compose.ui.hapticfeedback.HapticFeedback) {
    val btn = state.currentPage?.buttons?.firstOrNull { it.position == pos }
    if (btn == null) {
        Box(Modifier.fillMaxSize())
        return
    }
    DeckKey(
        button = btn,
        toggled = state.toggles[btn.uid] == true,
        pressedState = state.pressed[btn.uid],
        isPending = state.pressed.containsKey(btn.uid),
        editMode = false,
        selected = false,
        size = size,
        onClick = {
            if (vm.prefs.haptics) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            vm.press(btn)
        },
        onLongClick = {},
    )
}
