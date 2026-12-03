package sk.streamdeck.app

import android.app.Application
import android.os.Build
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import sk.streamdeck.app.data.Api
import sk.streamdeck.app.data.ApiException
import sk.streamdeck.app.data.AppJson
import sk.streamdeck.app.data.ButtonKind
import sk.streamdeck.app.data.DeckButton
import sk.streamdeck.app.data.DeckPage
import sk.streamdeck.app.data.DeckProfile
import sk.streamdeck.app.data.HostDevice
import sk.streamdeck.app.data.Prefs
import sk.streamdeck.app.data.User
import sk.streamdeck.app.data.defaultProfile
import sk.streamdeck.app.data.newUid
import sk.streamdeck.app.net.DeckUdp
import sk.streamdeck.app.net.DiscoveredHost
import sk.streamdeck.app.net.SendResult
import sk.streamdeck.app.security.BiometricAuth
import sk.streamdeck.app.update.AppUpdater
import sk.streamdeck.app.update.UpdateInfo
import java.io.File
import java.net.InetAddress

enum class HostStatus { UNKNOWN, ONLINE, OFFLINE }

data class UiState(
    val user: User? = null,
    val sessionChecked: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val profiles: List<DeckProfile> = emptyList(),
    val activeProfileUid: String? = null,
    val pageStack: List<String> = emptyList(), // uid stránok (posledná = aktuálna)
    val editMode: Boolean = false,
    val hosts: List<HostDevice> = emptyList(),
    val discovered: Map<String, DiscoveredHost> = emptyMap(),
    val activeHostUid: String? = null,
    val hostStatus: HostStatus = HostStatus.UNKNOWN,
    val toggles: Map<String, Boolean> = emptyMap(),
    val pressed: Map<String, Boolean?> = emptyMap(), // null = odosiela sa, true = ok, false = chyba
    val syncing: Boolean = false,
    val update: UpdateInfo? = null,
    val updateProgress: Int? = null,
    val bioEnabled: Boolean = false,
    val theme: String = "system",
    val displayMode: Boolean = false,
    val pinScreen: Boolean = false,
    val displayFill: Boolean = true,
    val dynamicColor: Boolean = true,
) {
    val activeProfile: DeckProfile? get() = profiles.firstOrNull { it.uid == activeProfileUid } ?: profiles.firstOrNull()
    val currentPage: DeckPage?
        get() {
            val p = activeProfile ?: return null
            return pageStack.lastOrNull()?.let { p.page(it) } ?: p.rootPages.firstOrNull()
        }
    val activeHost: HostDevice? get() = hosts.firstOrNull { it.deviceUid == activeHostUid } ?: hosts.firstOrNull { it.platform == "windows" }
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val prefs = Prefs(app)
    private val api = Api(prefs)
    private val udp = DeckUdp(app, prefs.deviceUid)
    val updater = AppUpdater(app, api)

    private val _state = MutableStateFlow(UiState(
        theme = prefs.theme, dynamicColor = prefs.dynamicColor, bioEnabled = prefs.bioTokenEnc != null,
        displayMode = prefs.displayMode, pinScreen = prefs.pinScreen, displayFill = prefs.displayFill,
    ))
    val state: StateFlow<UiState> = _state.asStateFlow()
    private var syncJob: Job? = null

    init {
        viewModelScope.launch { restoreSession() }
        viewModelScope.launch { checkUpdate(false) }
    }

    // ---------------------------------------------------------------- session

    private suspend fun restoreSession() {
        val userJson = prefs.userJson
        if (prefs.token != null && userJson != null) {
            val user = runCatching { AppJson.decodeFromString(User.serializer(), userJson) }.getOrNull()
            if (user != null) {
                _state.update { it.copy(user = user) }
                loadLocal(user.id)
                try {
                    api.me()
                    afterLogin()
                } catch (e: ApiException) {
                    if (e.code == "UNAUTHORIZED") logoutLocal() // token expiroval
                }
            }
        }
        _state.update { it.copy(sessionChecked = true) }
    }

    fun login(login: String, password: String) = authCall { api.login(login, password) }
    fun register(email: String, username: String, password: String) = authCall { api.register(email, username, password) }

    fun biometricLogin(activity: FragmentActivity) {
        val enc = prefs.bioTokenEnc ?: return
        viewModelScope.launch {
            val token = BiometricAuth.decrypt(activity, enc, prefs.bioUsername)
            token.onFailure { e -> _state.update { it.copy(error = e.message) }; return@launch }
            authCall { api.bioLogin(prefs.bioUserId, token.getOrThrow()) }
        }
    }

    private fun authCall(block: suspend () -> kotlinx.serialization.json.JsonObject) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            try {
                val r = block()
                prefs.token = r["token"]!!.jsonPrimitive.content
                val user = AppJson.decodeFromJsonElement(User.serializer(), r["user"]!!)
                prefs.userJson = AppJson.encodeToString(User.serializer(), user)
                _state.update { it.copy(user = user) }
                loadLocal(user.id)
                afterLogin()
            } catch (e: ApiException) {
                if (e.code == "BAD_CREDENTIALS" && prefs.bioTokenEnc != null && _state.value.user == null) {
                    // neplatný biometrický token
                }
                _state.update { it.copy(error = e.message) }
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "Chyba") }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    private suspend fun afterLogin() {
        runCatching { api.registerDevice(Build.MANUFACTURER + " " + Build.MODEL, BuildConfig.VERSION_NAME) }
        refreshHosts()
        pullProfiles()
    }

    fun enableBiometric(activity: FragmentActivity) {
        viewModelScope.launch {
            try {
                val r = api.bioEnable()
                val token = r["bio_token"]!!.jsonPrimitive.content
                val enc = BiometricAuth.encrypt(activity, token).getOrThrow()
                prefs.bioTokenEnc = enc
                prefs.bioUserId = r["user_id"]!!.jsonPrimitive.int
                prefs.bioUsername = _state.value.user?.username
                _state.update { it.copy(bioEnabled = true, message = "Prihlásenie odtlačkom je zapnuté") }
            } catch (e: Exception) {
                _state.update { it.copy(error = "Biometria: ${e.message}") }
            }
        }
    }

    fun disableBiometric() {
        viewModelScope.launch {
            runCatching { api.bioDisable() }
            BiometricAuth.deleteKey()
            prefs.bioTokenEnc = null
            _state.update { it.copy(bioEnabled = false, message = "Prihlásenie odtlačkom je vypnuté") }
        }
    }

    fun logout() {
        viewModelScope.launch {
            runCatching { api.logout() }
            logoutLocal()
        }
    }

    private fun logoutLocal() {
        prefs.clearSession()
        prefs.displayMode = false
        _state.update { UiState(sessionChecked = true, theme = it.theme, dynamicColor = it.dynamicColor, bioEnabled = prefs.bioTokenEnc != null,
            pinScreen = it.pinScreen, displayFill = it.displayFill) }
    }

    // ---------------------------------------------------------------- profiles

    private fun localFile(userId: Int) = File(getApplication<Application>().filesDir, "profiles_$userId.json")

    private fun loadLocal(userId: Int) {
        val f = localFile(userId)
        val list = runCatching {
            AppJson.decodeFromString(ListSerializer(DeckProfile.serializer()), f.readText())
        }.getOrNull().orEmpty().ifEmpty { listOf(defaultProfile()) }
        val active = prefs.activeProfileUid?.takeIf { uid -> list.any { it.uid == uid } } ?: list.first().uid
        val hosts = runCatching { AppJson.decodeFromString(ListSerializer(HostDevice.serializer()), prefs.hostsJson!!) }.getOrNull().orEmpty()
        _state.update { it.copy(profiles = list, activeProfileUid = active, pageStack = emptyList(), hosts = hosts, activeHostUid = prefs.activeHostUid) }
    }

    private fun saveLocal() {
        val s = _state.value
        val u = s.user ?: return
        runCatching { localFile(u.id).writeText(AppJson.encodeToString(ListSerializer(DeckProfile.serializer()), s.profiles)) }
    }

    private suspend fun pullProfiles() {
        _state.update { it.copy(syncing = true) }
        try {
            val remote = api.allProfiles()
            if (remote.isEmpty()) {
                _state.value.profiles.forEach { p -> api.saveProfile(p) }
            } else {
                val active = prefs.activeProfileUid?.takeIf { uid -> remote.any { it.uid == uid } } ?: remote.first().uid
                _state.update { it.copy(profiles = remote, activeProfileUid = active) }
                saveLocal()
            }
        } catch (e: Exception) {
            _state.update { it.copy(message = "Synchronizácia zlyhala: ${e.message}") }
        } finally {
            _state.update { it.copy(syncing = false) }
        }
    }

    fun syncNow() = viewModelScope.launch {
        _state.value.profiles.forEach { runCatching { api.saveProfile(it) } }
        pullProfiles()
        refreshHosts()
        _state.update { it.copy(message = "Synchronizované") }
    }

    private fun scheduleUpload(profileUid: String) {
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            delay(1200)
            val p = _state.value.profiles.firstOrNull { it.uid == profileUid } ?: return@launch
            _state.update { it.copy(syncing = true) }
            try {
                val rev = api.saveProfile(p)
                updateProfile(profileUid, upload = false) { it.copy(revision = rev) }
            } catch (e: Exception) {
                _state.update { it.copy(message = "Uložené len lokálne: ${e.message}") }
            } finally {
                _state.update { it.copy(syncing = false) }
            }
        }
    }

    private fun updateProfile(uid: String, upload: Boolean = true, f: (DeckProfile) -> DeckProfile) {
        _state.update { s -> s.copy(profiles = s.profiles.map { if (it.uid == uid) f(it) else it }) }
        saveLocal()
        if (upload) scheduleUpload(uid)
    }

    fun selectProfile(uid: String) {
        prefs.activeProfileUid = uid
        _state.update { it.copy(activeProfileUid = uid, pageStack = emptyList()) }
    }

    fun addProfile(name: String, rows: Int, cols: Int) {
        val p = DeckProfile(name = name, rows = rows, cols = cols, sortOrder = _state.value.profiles.size)
        _state.update { it.copy(profiles = it.profiles + p) }
        selectProfile(p.uid)
        saveLocal()
        scheduleUpload(p.uid)
    }

    fun editProfile(uid: String, name: String, rows: Int, cols: Int) =
        updateProfile(uid) { it.copy(name = name, rows = rows.coerceIn(1, 10), cols = cols.coerceIn(1, 10)) }

    fun deleteProfile(uid: String) {
        if (_state.value.profiles.size <= 1) {
            _state.update { it.copy(error = "Musí zostať aspoň jeden profil") }
            return
        }
        _state.update { s -> s.copy(profiles = s.profiles.filterNot { it.uid == uid }) }
        if (_state.value.activeProfileUid == uid) selectProfile(_state.value.profiles.first().uid)
        saveLocal()
        viewModelScope.launch { runCatching { api.deleteProfile(uid) } }
    }

    fun duplicateProfile(uid: String) {
        val src = _state.value.profiles.firstOrNull { it.uid == uid } ?: return
        val json = AppJson.encodeToString(DeckProfile.serializer(), src)
        // nové uid pre všetko
        var copy = AppJson.decodeFromString(DeckProfile.serializer(), json)
        val pageMap = copy.pages.associate { it.uid to newUid("pg") }
        copy = copy.copy(
            uid = newUid("p"), name = src.name + " (kópia)", revision = 0,
            pages = copy.pages.map { pg ->
                pg.copy(uid = pageMap[pg.uid]!!, parentUid = pg.parentUid?.let { pageMap[it] },
                    buttons = pg.buttons.map { b -> b.copy(uid = newUid("b"), targetUid = b.targetUid?.let { pageMap[it] ?: it }) })
            },
        )
        _state.update { it.copy(profiles = it.profiles + copy) }
        saveLocal()
        scheduleUpload(copy.uid)
    }

    // ---------------------------------------------------------------- pages

    fun addPage() {
        val p = _state.value.activeProfile ?: return
        val page = DeckPage(name = "Strana ${p.rootPages.size + 1}", sortOrder = p.rootPages.size)
        updateProfile(p.uid) { it.copy(pages = it.pages + page) }
        _state.update { it.copy(pageStack = listOf(page.uid)) }
    }

    fun renamePage(pageUid: String, name: String) {
        val p = _state.value.activeProfile ?: return
        updateProfile(p.uid) { pr -> pr.copy(pages = pr.pages.map { if (it.uid == pageUid) it.copy(name = name) else it }) }
    }

    fun deletePage(pageUid: String) {
        val p = _state.value.activeProfile ?: return
        if (p.rootPages.size <= 1 && p.page(pageUid)?.isFolder == false) {
            _state.update { it.copy(error = "Profil musí mať aspoň jednu stranu") }
            return
        }
        val toRemove = mutableSetOf(pageUid)
        var changed = true
        while (changed) { // aj vnorené zložky
            val more = p.pages.filter { it.parentUid in toRemove && it.uid !in toRemove }.map { it.uid }
            changed = more.isNotEmpty()
            toRemove += more
        }
        updateProfile(p.uid) { pr -> pr.copy(pages = pr.pages.filterNot { it.uid in toRemove }) }
        _state.update { it.copy(pageStack = emptyList()) }
    }

    fun goToRootPage(index: Int) {
        val pages = _state.value.activeProfile?.rootPages ?: return
        pages.getOrNull(index)?.let { pg -> _state.update { it.copy(pageStack = listOf(pg.uid)) } }
    }

    private fun shiftPage(delta: Int) {
        val s = _state.value
        val pages = s.activeProfile?.rootPages ?: return
        if (pages.isEmpty()) return
        val curRoot = s.pageStack.firstOrNull() ?: pages.first().uid
        val idx = pages.indexOfFirst { it.uid == curRoot }.coerceAtLeast(0)
        val next = pages[(idx + delta + pages.size) % pages.size]
        _state.update { it.copy(pageStack = listOf(next.uid)) }
    }

    fun nextPage() = shiftPage(1)
    fun prevPage() = shiftPage(-1)

    fun back() {
        _state.update { s ->
            if (s.pageStack.size > 1) s.copy(pageStack = s.pageStack.dropLast(1))
            else s
        }
    }

    fun canGoBack() = _state.value.pageStack.size > 1

    // ---------------------------------------------------------------- buttons

    fun toggleEdit() = _state.update { it.copy(editMode = !it.editMode) }

    fun saveButton(pageUid: String, button: DeckButton) {
        val p = _state.value.activeProfile ?: return
        var b = button
        var newFolder: DeckPage? = null
        if (b.kind == ButtonKind.FOLDER && (b.targetUid == null || p.page(b.targetUid) == null)) {
            val backBtn = DeckButton(position = 0, kind = ButtonKind.BACK, label = "Späť", iconType = "material", iconValue = "ArrowBack", bgColor = "#FF616161")
            newFolder = DeckPage(parentUid = pageUid, name = b.label ?: "Zložka", isFolder = true, buttons = listOf(backBtn))
            b = b.copy(targetUid = newFolder.uid)
        }
        updateProfile(p.uid) { pr ->
            val pages = pr.pages.map { pg ->
                when {
                    pg.uid == pageUid -> pg.copy(buttons = pg.buttons.filterNot { it.uid == b.uid || it.position == b.position } + b)
                    b.kind == ButtonKind.FOLDER && pg.uid == b.targetUid -> pg.copy(name = b.label ?: pg.name)
                    else -> pg
                }
            }
            pr.copy(pages = if (newFolder != null) pages + newFolder else pages)
        }
    }

    fun deleteButton(pageUid: String, buttonUid: String) {
        val p = _state.value.activeProfile ?: return
        val btn = p.page(pageUid)?.buttons?.firstOrNull { it.uid == buttonUid } ?: return
        updateProfile(p.uid) { pr ->
            pr.copy(pages = pr.pages.map { pg -> if (pg.uid == pageUid) pg.copy(buttons = pg.buttons.filterNot { it.uid == buttonUid }) else pg })
        }
        if (btn.kind == ButtonKind.FOLDER && btn.targetUid != null) deletePage(btn.targetUid)
    }

    /** Presun / výmena dvoch pozícií na stránke. */
    fun moveButton(pageUid: String, from: Int, to: Int) {
        if (from == to) return
        val p = _state.value.activeProfile ?: return
        updateProfile(p.uid) { pr ->
            pr.copy(pages = pr.pages.map { pg ->
                if (pg.uid != pageUid) pg else pg.copy(buttons = pg.buttons.map {
                    when (it.position) {
                        from -> it.copy(position = to)
                        to -> it.copy(position = from)
                        else -> it
                    }
                })
            })
        }
    }

    fun press(button: DeckButton) {
        when (button.kind) {
            ButtonKind.FOLDER -> button.targetUid?.let { t -> _state.update { it.copy(pageStack = it.pageStackOrRoot() + t) } }
            ButtonKind.BACK -> back()
            ButtonKind.NEXT_PAGE -> nextPage()
            ButtonKind.PREV_PAGE -> prevPage()
            ButtonKind.PROFILE -> button.targetUid?.let { selectProfile(it) }
            else -> sendActions(button)
        }
    }

    private fun UiState.pageStackOrRoot(): List<String> =
        pageStack.ifEmpty { listOfNotNull(activeProfile?.rootPages?.firstOrNull()?.uid) }

    private fun sendActions(button: DeckButton) {
        val s = _state.value
        val toggled = s.toggles[button.uid] == true
        val actions = if (button.isToggle && toggled) button.altActions else button.actions
        if (actions.isEmpty()) {
            _state.update { it.copy(message = "Tlačidlo nemá žiadnu akciu – uprav ho v režime úprav") }
            return
        }
        val host = button.hostUid?.let { uid -> s.hosts.firstOrNull { it.deviceUid == uid } } ?: s.activeHost
        if (host == null || host.udpSecret == null) {
            _state.update { it.copy(error = "Nie je vybraný žiadny PC. Spusti Windows aplikáciu, prihlás sa rovnakým účtom a obnov zoznam PC.") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(pressed = it.pressed + (button.uid to null)) }
            val target = resolveAddress(host)
            val result = if (target == null) SendResult.Error("NO_ADDRESS", "Neznáma IP adresa PC – vyhľadaj PC v sieti")
            else udp.exec(target.first, target.second, host.deviceUid, host.udpSecret, button.uid, button.label, actions,
                _state.value.discovered[host.deviceUid]?.maxV ?: DeckUdp.VERSION)
            if (result is SendResult.Error && result.code == "TIMEOUT") {
                // skús znovu nájsť PC (mohla sa zmeniť IP)
                discover()
            }
            val ok = result is SendResult.Ok
            _state.update { st ->
                st.copy(
                    pressed = st.pressed + (button.uid to ok),
                    hostStatus = if (ok) HostStatus.ONLINE else if ((result as SendResult.Error).code == "TIMEOUT") HostStatus.OFFLINE else st.hostStatus,
                    toggles = if (ok && button.isToggle) st.toggles + (button.uid to !toggled) else st.toggles,
                    error = (result as? SendResult.Error)?.message ?: st.error,
                )
            }
            delay(600)
            _state.update { st -> st.copy(pressed = st.pressed - button.uid) }
        }
    }

    private fun resolveAddress(h: HostDevice): Pair<InetAddress, Int>? {
        _state.value.discovered[h.deviceUid]?.let { return it.address to it.port }
        val ip = h.lastIp ?: return null
        return runCatching { InetAddress.getByName(ip) }.getOrNull()?.let { it to (h.udpPort ?: DeckUdp.COMMAND_PORT) }
    }

    // ---------------------------------------------------------------- hosts

    fun refreshHosts() = viewModelScope.launch {
        try {
            val all = api.devices().filter { it.platform == "windows" }
            prefs.hostsJson = AppJson.encodeToString(ListSerializer(HostDevice.serializer()), all)
            _state.update { s ->
                s.copy(hosts = all, activeHostUid = s.activeHostUid?.takeIf { uid -> all.any { it.deviceUid == uid } } ?: all.firstOrNull()?.deviceUid)
            }
        } catch (e: Exception) {
            _state.update { it.copy(message = "Zoznam PC sa nepodarilo načítať: ${e.message}") }
        }
        discover()
    }

    fun discover() = viewModelScope.launch {
        val extra = _state.value.hosts.mapNotNull { h -> h.lastIp?.let { runCatching { InetAddress.getByName(it) }.getOrNull() } }
        val found = runCatching { udp.discover(extraTargets = extra) }.getOrDefault(emptyList())
        _state.update { s ->
            val merged = s.discovered + found.associateBy { it.hostUid }
            s.copy(discovered = merged, hostStatus = if (s.activeHost?.deviceUid in found.map { it.hostUid }) HostStatus.ONLINE else s.hostStatus)
        }
    }

    fun selectHost(uid: String) {
        prefs.activeHostUid = uid
        _state.update { it.copy(activeHostUid = uid, hostStatus = HostStatus.UNKNOWN) }
        ping()
    }

    fun forgetHost(uid: String) = viewModelScope.launch {
        runCatching { api.deleteDevice(uid) }
        refreshHosts()
    }

    fun ping() = viewModelScope.launch {
        val h = _state.value.activeHost ?: return@launch
        val secret = h.udpSecret ?: return@launch
        val t = resolveAddress(h) ?: return@launch
        val r = udp.ping(t.first, t.second, h.deviceUid, secret)
        _state.update {
            it.copy(
                hostStatus = if (r is SendResult.Ok) HostStatus.ONLINE else HostStatus.OFFLINE,
                message = if (r is SendResult.Ok) "${h.name}: spojenie OK (${r.rttMs} ms)" else "${h.name}: ${(r as SendResult.Error).message}",
            )
        }
    }

    // ---------------------------------------------------------------- settings / update

    fun setTheme(t: String) { prefs.theme = t; _state.update { it.copy(theme = t) }; pushSettings() }
    fun setDynamicColor(v: Boolean) { prefs.dynamicColor = v; _state.update { it.copy(dynamicColor = v) } }

    private fun pushSettings() = viewModelScope.launch {
        runCatching { api.saveSettings(mapOf("android.theme" to prefs.theme)) }
    }

    fun setDisplayMode(on: Boolean) {
        prefs.displayMode = on
        _state.update { it.copy(displayMode = on, editMode = false) }
    }

    fun setPinScreen(on: Boolean) { prefs.pinScreen = on; _state.update { it.copy(pinScreen = on) } }
    fun setDisplayFill(on: Boolean) { prefs.displayFill = on; _state.update { it.copy(displayFill = on) } }

    fun setApiUrl(url: String) { prefs.apiBaseUrl = url }

    fun checkUpdate(manual: Boolean) = viewModelScope.launch {
        val info = runCatching { updater.check() }.getOrNull()
        _state.update {
            it.copy(
                update = info?.takeIf { manual || it.versionCode != prefs.skippedVersionCode },
                message = if (manual && info == null) "Máš najnovšiu verziu (${BuildConfig.VERSION_NAME})" else it.message,
            )
        }
    }

    fun skipUpdate() {
        _state.value.update?.let { prefs.skippedVersionCode = it.versionCode }
        _state.update { it.copy(update = null) }
    }

    fun installUpdate() = viewModelScope.launch {
        val info = _state.value.update ?: return@launch
        if (!updater.canInstall()) {
            updater.openInstallPermissionSettings()
            _state.update { it.copy(message = "Povoľ inštaláciu z tohto zdroja a skús znova") }
            return@launch
        }
        try {
            _state.update { it.copy(updateProgress = 0) }
            updater.downloadAndInstall(info) { p -> _state.update { it.copy(updateProgress = p) } }
        } catch (e: Exception) {
            _state.update { it.copy(error = "Aktualizácia zlyhala: ${e.message}") }
        } finally {
            _state.update { it.copy(updateProgress = null) }
        }
    }

    fun clearMessages() = _state.update { it.copy(error = null, message = null) }
}
