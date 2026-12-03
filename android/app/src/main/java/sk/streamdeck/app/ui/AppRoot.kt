package sk.streamdeck.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import sk.streamdeck.app.BuildConfig
import sk.streamdeck.app.HostStatus
import sk.streamdeck.app.MainViewModel
import sk.streamdeck.app.UiState
import sk.streamdeck.app.data.DeckButton
import sk.streamdeck.app.security.BiometricAuth

private data class EditTarget(val pageUid: String, val position: Int, val button: DeckButton?)

@Composable
fun AppRoot(vm: MainViewModel, state: UiState, activity: FragmentActivity) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message, state.error) {
        val msg = state.error ?: state.message
        if (msg != null && state.user != null) {
            snackbar.showSnackbar(msg)
            vm.clearMessages()
        }
    }

    Box(Modifier.fillMaxSize()) {
        when {
            !state.sessionChecked -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            state.user == null -> LoginScreen(vm, state, activity)
            state.displayMode -> DisplayModeScreen(vm, state)
            else -> MainArea(vm, state, activity)
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }
}

@Composable
private fun MainArea(vm: MainViewModel, state: UiState, activity: FragmentActivity) {
    var screen by rememberSaveable { mutableStateOf("deck") }
    var edit by remember { mutableStateOf<EditTarget?>(null) }

    BackHandler(enabled = screen != "deck" || state.pageStack.size > 1 || state.editMode) {
        when {
            screen != "deck" -> screen = "deck"
            state.editMode -> vm.toggleEdit()
            else -> vm.back()
        }
    }

    when (screen) {
        "settings" -> SettingsScreen(vm, state, activity, onBack = { screen = "deck" }, onHosts = { screen = "hosts" })
        "hosts" -> HostsScreen(vm, state, onBack = { screen = "deck" })
        else -> DeckScreen(vm, state, onSettings = { screen = "settings" }, onHosts = { screen = "hosts" },
            onEditButton = { pg, pos, b -> edit = EditTarget(pg, pos, b) })
    }

    edit?.let { t ->
        ButtonEditor(
            state = state,
            initial = t.button ?: DeckButton(position = t.position),
            isNew = t.button == null,
            onSave = { vm.saveButton(t.pageUid, it.copy(position = t.position)); edit = null },
            onDelete = { t.button?.let { vm.deleteButton(t.pageUid, it.uid) }; edit = null },
            onDismiss = { edit = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: MainViewModel, state: UiState, activity: FragmentActivity, onBack: () -> Unit, onHosts: () -> Unit) {
    var apiDialog by remember { mutableStateOf(false) }
    var haptics by remember { mutableStateOf(vm.prefs.haptics) }
    var keepOn by remember { mutableStateOf(vm.prefs.keepScreenOn) }
    val bioAvailable = remember { BiometricAuth.isAvailable(activity) }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Nastavenia") }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Späť") }
        })
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            ListItem(
                headlineContent = { Text(state.user?.username ?: "") },
                supportingContent = { Text(state.user?.email ?: "") },
                leadingContent = { Icon(Icons.Filled.AccountCircle, null, Modifier.size(40.dp)) },
            )
            HorizontalDivider()

            Header("Vzhľad")
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("system" to "Podľa systému", "light" to "Svetlý", "dark" to "Tmavý").forEach { (v, l) ->
                    FilterChip(selected = state.theme == v, onClick = { vm.setTheme(v) }, label = { Text(l) },
                        leadingIcon = {
                            Icon(when (v) { "light" -> Icons.Filled.LightMode; "dark" -> Icons.Filled.DarkMode; else -> Icons.Filled.BrightnessAuto }, null)
                        })
                }
            }
            SwitchRow("Farby podľa tapety (Material You)", state.dynamicColor) { vm.setDynamicColor(it) }
            SwitchRow("Vibrácia pri stlačení", haptics) { haptics = it; vm.prefs.haptics = it }
            SwitchRow("Nevypínať obrazovku", keepOn) { keepOn = it; vm.prefs.keepScreenOn = it }

            Header("Režim zobrazenia")
            ListItem(
                headlineContent = { Text("Spustiť režim zobrazenia") },
                supportingContent = { Text("Len tlačidlá cez celú obrazovku. Ukončenie: 5× ťuknúť do pravého horného rohu.") },
                leadingContent = { Icon(Icons.Filled.Fullscreen, null) },
                modifier = Modifier.clickableItem { vm.setDisplayMode(true); onBack() },
            )
            SwitchRow("Tlačidlá vyplnia celú plochu (nie štvorce)", state.displayFill) { vm.setDisplayFill(it) }
            SwitchRow("Pripnúť obrazovku (aplikácia sa nedá zavrieť ani prepnúť)", state.pinScreen) { vm.setPinScreen(it) }

            Header("Zabezpečenie")
            if (bioAvailable) {
                SwitchRow("Prihlásenie odtlačkom prsta", state.bioEnabled) { on ->
                    if (on) vm.enableBiometric(activity) else vm.disableBiometric()
                }
            } else {
                ListItem(headlineContent = { Text("Odtlačok prsta nie je na tomto zariadení dostupný") },
                    leadingContent = { Icon(Icons.Filled.Fingerprint, null) })
            }

            Header("Pripojenie")
            ListItem(
                headlineContent = { Text("Počítače (Windows)") },
                supportingContent = { Text(state.activeHost?.name ?: "Žiadny vybraný") },
                leadingContent = { Icon(Icons.Filled.Computer, null) },
                modifier = Modifier.clickableItem(onHosts),
            )
            ListItem(
                headlineContent = { Text("Synchronizovať teraz") },
                supportingContent = { Text("Profily a tlačidlá sa ukladajú do databázy") },
                leadingContent = { Icon(Icons.Filled.Sync, null) },
                modifier = Modifier.clickableItem { vm.syncNow() },
            )
            ListItem(
                headlineContent = { Text("Adresa servera API") },
                supportingContent = { Text(vm.prefs.apiBaseUrl) },
                leadingContent = { Icon(Icons.Filled.Dns, null) },
                modifier = Modifier.clickableItem { apiDialog = true },
            )

            Header("Aplikácia")
            ListItem(
                headlineContent = { Text("Skontrolovať aktualizácie") },
                supportingContent = { Text("Verzia ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})") },
                leadingContent = { Icon(Icons.Filled.SystemUpdate, null) },
                modifier = Modifier.clickableItem { vm.checkUpdate(true) },
            )
            ListItem(
                headlineContent = { Text("Odhlásiť sa", color = MaterialTheme.colorScheme.error) },
                leadingContent = { Icon(Icons.AutoMirrored.Filled.Logout, null, tint = MaterialTheme.colorScheme.error) },
                modifier = Modifier.clickableItem { vm.logout() },
            )
            Spacer(Modifier.height(32.dp))
        }
    }

    if (apiDialog) {
        var url by remember { mutableStateOf(vm.prefs.apiBaseUrl) }
        AlertDialog(
            onDismissRequest = { apiDialog = false },
            title = { Text("Adresa servera API") },
            text = { OutlinedTextField(url, { url = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.setApiUrl(url); apiDialog = false }) { Text("Uložiť") } },
            dismissButton = { TextButton(onClick = { apiDialog = false }) { Text("Zrušiť") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostsScreen(vm: MainViewModel, state: UiState, onBack: () -> Unit) {
    LaunchedEffect(Unit) { vm.refreshHosts() }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Počítače") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Späť") } },
            actions = { IconButton(onClick = { vm.refreshHosts() }) { Icon(Icons.Filled.Refresh, "Obnoviť") } },
        )
    }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(
                    "Na počítači spusti aplikáciu StreamDeck Host a prihlás sa rovnakým účtom. PC sa tu objaví automaticky. " +
                        "Telefón a PC musia byť v rovnakej sieti (Wi-Fi).",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.hosts.isEmpty()) item { Text("Zatiaľ žiadny PC", fontWeight = FontWeight.Bold) }
            items(state.hosts, key = { it.deviceUid }) { h ->
                val online = state.discovered[h.deviceUid]
                val active = state.activeHost?.deviceUid == h.deviceUid
                Card(
                    onClick = { vm.selectHost(h.deviceUid) },
                    colors = if (active) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer) else CardDefaults.cardColors(),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Computer, null, Modifier.size(32.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(h.name, fontWeight = FontWeight.Bold)
                            Text(
                                if (online != null) "Online · ${online.address.hostAddress}:${online.port} · v${online.appVersion ?: "?"}"
                                else "Nenájdený v sieti · posledná IP ${h.lastIp ?: "?"}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (active) Text(
                                when (state.hostStatus) { HostStatus.ONLINE -> "Aktívny · spojenie OK"; HostStatus.OFFLINE -> "Aktívny · neodpovedá"; else -> "Aktívny" },
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (active) IconButton(onClick = { vm.ping() }) { Icon(Icons.Filled.NetworkCheck, "Test spojenia") }
                        IconButton(onClick = { vm.forgetHost(h.deviceUid) }) { Icon(Icons.Filled.Delete, "Odstrániť") }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(t: String) {
    Text(t, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp))
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        trailingContent = { Switch(checked, onChange) },
        modifier = Modifier.clickableItem { onChange(!checked) },
    )
}

private fun Modifier.clickableItem(onClick: () -> Unit) = this.then(Modifier.combinedClickableCompat(onClick))
