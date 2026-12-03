package com.example.viewmodel

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CallInfo
import com.example.data.ConnectionConfig
import com.example.data.DiscoveredPc
import com.example.data.LanDiscoveryEngine
import com.example.data.PcNotification
import com.example.data.PhoneMicStreamer
import com.example.data.PreferencesStore
import com.example.data.ProtocolMode
import com.example.data.RemoteTab
import com.example.data.SavedPcProfile
import com.example.data.WindrigoClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class WindrigoUiState(
    val isAuthenticated: Boolean = false,
    val activePcName: String = "Windows PC",
    val activePcEndpoint: String = "",
    val hostInput: String = "",
    val nicknameInput: String = "",
    val pinInput: String = "1234",
    val protocolMode: ProtocolMode = ProtocolMode.AUTO,
    val customPort: Int? = null,
    val rememberPin: Boolean = true,
    val autoReconnect: Boolean = true,
    val isConnecting: Boolean = false,
    val loginError: String? = null,
    val pairingHint: String? = null,
    val wsConnected: Boolean = false,

    // Discovery & Saved Profiles
    val savedProfiles: List<SavedPcProfile> = emptyList(),
    val discoveredPcs: List<DiscoveredPc> = emptyList(),
    val isScanningWifi: Boolean = false,
    val scanProgress: Float = 0f,
    val scanStatusMessage: String = "Tap Scan Wi-Fi to detect nearby Windrigo PCs.",
    val localWifiIp: String? = null,
    val showQrScanner: Boolean = false,
    val showSetupGuide: Boolean = false,

    // Workspace & Live Screen
    val selectedTab: RemoteTab = RemoteTab.REMOTE_HUB,
    val showScreen: Boolean = false,
    val isFullscreenScreen: Boolean = false,
    val screenFrame: Bitmap? = null,
    val screenZoom: Float = 1.0f,

    // Trackpad & Hardware
    val sensitivity: Float = 1.8f,
    val autoType: Boolean = false,
    val isDragging: Boolean = false,

    val cpu: Int = 0,
    val ram: Int = 0,
    val battery: Int? = null,
    val plugged: Boolean = false,
    val volume: Int = 50,
    val brightness: Int = 70,

    // Calls & Notifications
    val call: CallInfo = CallInfo(),
    val notifications: List<PcNotification> = emptyList(),
    val hasUnreadAlerts: Boolean = false,
    val activeToast: PcNotification? = null,

    // Typing & Voice
    val searchText: String = "",
    val isVoiceDictating: Boolean = false,

    val dialNumber: String = "",
    val isPhoneMicLive: Boolean = false,

    val aiInput: String = "",
    val aiReply: String = "Try: \"Open Spotify and play my gym playlist\" or \"Mera system slow lag raha hai, background apps band karde\"",
    val isAiListening: Boolean = false,

    val customUrlInput: String = "",
    val clipboardText: String = "",
    val pendingPowerConfirmation: String? = null,
    val footerStatus: String = "WINDRIGO • WEBSOCKET 120HZ ZERO-LAG TRACKPAD"
)

class WindrigoViewModel(application: Application) : AndroidViewModel(application) {

    private val client = WindrigoClient()
    private val prefs = PreferencesStore(application)
    private val discoveryEngine = LanDiscoveryEngine()
    private val micStreamer = PhoneMicStreamer()

    private val _uiState = MutableStateFlow(WindrigoUiState())
    val uiState: StateFlow<WindrigoUiState> = _uiState.asStateFlow()

    private var activeConfig: ConnectionConfig? = null
    private var activeToken: String? = null

    private var discoveryJob: Job? = null
    private var syncJob: Job? = null
    private var wsReconnectJob: Job? = null
    private var videoStreamJob: Job? = null
    private var toastDismissJob: Job? = null
    private var ringJob: Job? = null
    private var volumeSliderJob: Job? = null
    private var brightnessSliderJob: Job? = null

    private var lastClipboardFromServer: String = ""
    private var isClipboardFocused: Boolean = false
    private var lastNotificationId: String = ""

    init {
        viewModelScope.launch {
            val saved = prefs.settingsFlow.first()
            val topProfile = saved.savedProfiles.firstOrNull()
            _uiState.update {
                it.copy(
                    hostInput = saved.lastHost.ifBlank { topProfile?.host.orEmpty() },
                    nicknameInput = topProfile?.name.orEmpty(),
                    pinInput = topProfile?.rememberedPin ?: "1234",
                    protocolMode = saved.protocolMode,
                    sensitivity = saved.sensitivity,
                    autoType = saved.autoType,
                    autoReconnect = saved.autoReconnect,
                    rememberPin = saved.rememberPinDefault,
                    savedProfiles = saved.savedProfiles
                )
            }

            // Silent 1-tap auto-reconnect on launch if enabled and PIN remembered
            if (saved.autoReconnect && topProfile != null && !topProfile.rememberedPin.isNullOrBlank()) {
                connectSavedProfile(topProfile, silentFailure = true)
            } else {
                startWifiDiscovery()
            }
        }

        // Keep savedProfiles reactive to updates
        viewModelScope.launch {
            prefs.settingsFlow.collect { saved ->
                _uiState.update {
                    it.copy(
                        savedProfiles = saved.savedProfiles,
                        autoReconnect = saved.autoReconnect
                    )
                }
            }
        }

        viewModelScope.launch {
            client.wsConnected.collect { connected ->
                _uiState.update { it.copy(wsConnected = connected) }
            }
        }
    }

    // --- Discovery, QR Pairing & Saved Profiles ---

    fun startWifiDiscovery() {
        discoveryJob?.cancel()
        val priorityHosts = buildList {
            _uiState.value.savedProfiles.forEach { add(it.host) }
            _uiState.value.hostInput.trim().takeIf { it.isNotBlank() }?.let { add(it) }
        }
        discoveryJob = viewModelScope.launch {
            discoveryEngine.scanSubnet(priorityHosts).collect { snap ->
                _uiState.update { state ->
                    val autoFillHost = if (state.hostInput.isBlank() && snap.discovered.isNotEmpty()) {
                        snap.discovered.first().host
                    } else {
                        state.hostInput
                    }
                    state.copy(
                        localWifiIp = snap.localIp,
                        isScanningWifi = snap.isScanning,
                        scanProgress = snap.progress,
                        discoveredPcs = snap.discovered,
                        scanStatusMessage = snap.statusMessage,
                        hostInput = autoFillHost
                    )
                }
            }
        }
    }

    fun openQrScanner() {
        _uiState.update { it.copy(showQrScanner = true, loginError = null) }
    }

    fun closeQrScanner() {
        _uiState.update { it.copy(showQrScanner = false) }
    }

    fun openSetupGuide() {
        _uiState.update { it.copy(showSetupGuide = true) }
    }

    fun closeSetupGuide() {
        _uiState.update { it.copy(showSetupGuide = false) }
    }

    fun onQrCodeScanned(rawPayload: String) {
        val parsed = ConnectionConfig.parseUserInput(rawPayload, defaultMode = ProtocolMode.AUTO)
        if (parsed == null) {
            _uiState.update {
                it.copy(
                    showQrScanner = false,
                    loginError = "Scanned QR code is not a Windrigo PC URL."
                )
            }
            return
        }

        vibrateClick(40L)
        val matchingSaved = _uiState.value.savedProfiles.firstOrNull {
            it.host.equals(parsed.host, ignoreCase = true)
        }
        val effectivePin = parsed.pinFromQr ?: matchingSaved?.rememberedPin ?: _uiState.value.pinInput

        _uiState.update {
            it.copy(
                showQrScanner = false,
                hostInput = parsed.host,
                protocolMode = parsed.protocolMode,
                customPort = parsed.customPort,
                nicknameInput = matchingSaved?.name ?: it.nicknameInput,
                pinInput = effectivePin,
                loginError = null,
                pairingHint = "QR paired: ${parsed.host} — unlocking..."
            )
        }

        // Auto-unlock immediately if we have a valid 4+ digit PIN
        if (effectivePin.length >= 4) {
            unlockRemote()
        }
    }

    fun selectDiscoveredPc(pc: DiscoveredPc) {
        vibrateClick(25L)
        val existing = _uiState.value.savedProfiles.firstOrNull {
            it.host.equals(pc.host, ignoreCase = true)
        }
        val mode = when {
            pc.httpsAvailable && pc.httpAvailable -> ProtocolMode.AUTO
            pc.httpsAvailable -> ProtocolMode.HTTPS
            else -> ProtocolMode.HTTP
        }
        val pinToUse = existing?.rememberedPin ?: _uiState.value.pinInput.ifBlank { "1234" }

        _uiState.update {
            it.copy(
                hostInput = pc.host,
                protocolMode = mode,
                customPort = null,
                nicknameInput = existing?.name ?: "PC (${pc.host.substringAfterLast('.')})",
                pinInput = pinToUse,
                loginError = null,
                pairingHint = "Selected ${pc.host} (${pc.transportLabel})"
            )
        }

        if (existing?.rememberedPin != null) {
            unlockRemote()
        }
    }

    fun connectSavedProfile(profile: SavedPcProfile, silentFailure: Boolean = false) {
        val pin = profile.rememberedPin
        _uiState.update {
            it.copy(
                hostInput = profile.host,
                nicknameInput = profile.name,
                protocolMode = if (profile.useHttps) ProtocolMode.AUTO else ProtocolMode.HTTP,
                customPort = profile.customPort,
                pinInput = pin ?: it.pinInput,
                loginError = null,
                pairingHint = "Connecting to ${profile.name}..."
            )
        }
        if (pin != null && pin.length >= 4) {
            unlockRemote(silentFailure = silentFailure)
        }
    }

    fun removeSavedProfile(profileId: String) {
        viewModelScope.launch {
            prefs.removeProfile(profileId)
        }
    }

    fun onHostChange(value: String) {
        _uiState.update { it.copy(hostInput = value, customPort = null, loginError = null, pairingHint = null) }
    }

    fun onNicknameChange(value: String) {
        _uiState.update { it.copy(nicknameInput = value.take(28)) }
    }

    fun onPinChange(value: String) {
        val digitsOnly = value.filter { it.isDigit() }.take(8)
        _uiState.update { it.copy(pinInput = digitsOnly, loginError = null) }
    }

    fun onProtocolModeChange(mode: ProtocolMode) {
        _uiState.update { it.copy(protocolMode = mode, customPort = null, loginError = null) }
    }

    fun onRememberPinChange(enabled: Boolean) {
        _uiState.update { it.copy(rememberPin = enabled) }
    }

    fun onAutoReconnectChange(enabled: Boolean) {
        _uiState.update { it.copy(autoReconnect = enabled) }
        viewModelScope.launch { prefs.saveAutoReconnect(enabled) }
    }

    fun unlockRemote(silentFailure: Boolean = false) {
        val state = _uiState.value
        val parsed = ConnectionConfig.parseUserInput(state.hostInput, defaultMode = state.protocolMode)
        val pin = state.pinInput.trim()

        if (parsed == null || parsed.host.isBlank()) {
            _uiState.update { it.copy(loginError = "Select a PC or enter your PC local IP address.") }
            return
        }
        if (pin.length < 4) {
            _uiState.update { it.copy(loginError = "Enter the 4-digit PIN shown on your PC.") }
            return
        }

        val resolvedMode = if (state.hostInput.contains("://")) parsed.protocolMode else state.protocolMode
        val resolvedPort = parsed.customPort ?: state.customPort
        val displayName = state.nicknameInput.trim().ifBlank { "PC (${parsed.host.substringAfterLast('.')})" }

        _uiState.update { it.copy(isConnecting = true, loginError = null) }

        viewModelScope.launch {
            val result = client.loginSmart(
                host = parsed.host,
                protocolMode = resolvedMode,
                customPort = resolvedPort,
                pin = pin
            )
            if (result.ok && result.token != null && result.resolvedConfig != null) {
                discoveryJob?.cancel()
                val cfg = result.resolvedConfig
                activeConfig = cfg
                activeToken = result.token

                val profile = SavedPcProfile(
                    id = cfg.cleanHost,
                    name = displayName,
                    host = cfg.cleanHost,
                    useHttps = cfg.useHttps,
                    customPort = cfg.customPort,
                    rememberedPin = if (state.rememberPin) pin else null,
                    lastConnectedAt = System.currentTimeMillis()
                )
                prefs.saveProfileAndConnection(
                    profile = profile,
                    protocolMode = resolvedMode,
                    rememberPinDefault = state.rememberPin
                )

                vibrateClick(35L)
                _uiState.update {
                    it.copy(
                        isAuthenticated = true,
                        isConnecting = false,
                        activePcName = displayName,
                        activePcEndpoint = cfg.baseUrl,
                        hostInput = cfg.cleanHost,
                        loginError = null,
                        pairingHint = null,
                        footerStatus = "Connected to ${cfg.baseUrl}"
                    )
                }
                startAuthenticatedLoops(cfg, result.token)
            } else {
                _uiState.update {
                    it.copy(
                        isConnecting = false,
                        pairingHint = null,
                        loginError = if (silentFailure) null else (result.error ?: "Invalid PIN or PC unreachable.")
                    )
                }
                if (silentFailure) {
                    startWifiDiscovery()
                }
            }
        }
    }

    fun lockRemote() {
        stopAuthenticatedLoops()
        viewModelScope.launch {
            if (_uiState.value.showScreen) {
                client.toggleScreen(false)
            }
            client.logout()
        }
        activeConfig = null
        activeToken = null
        lastNotificationId = ""
        lastClipboardFromServer = ""
        _uiState.update {
            it.copy(
                isAuthenticated = false,
                wsConnected = false,
                showScreen = false,
                isFullscreenScreen = false,
                screenFrame = null,
                isDragging = false,
                isPhoneMicLive = false,
                activeToast = null,
                hasUnreadAlerts = false,
                pendingPowerConfirmation = null,
                footerStatus = "WINDRIGO • WEBSOCKET 120HZ ZERO-LAG TRACKPAD"
            )
        }
        startWifiDiscovery()
    }

    private fun startAuthenticatedLoops(config: ConnectionConfig, token: String) {
        connectWebSocketLoop(config, token)
        startSyncPolling()
    }

    private fun stopAuthenticatedLoops() {
        wsReconnectJob?.cancel()
        wsReconnectJob = null
        syncJob?.cancel()
        syncJob = null
        videoStreamJob?.cancel()
        videoStreamJob = null
        stopRingFeedback()
        stopPhoneMicStreaming()
        client.disconnectWebSocket()
    }

    private fun connectWebSocketLoop(config: ConnectionConfig, token: String) {
        wsReconnectJob?.cancel()
        client.connectWebSocket(config, token) {
            if (_uiState.value.isAuthenticated) {
                wsReconnectJob?.cancel()
                wsReconnectJob = viewModelScope.launch {
                    delay(1400L)
                    val cfg = activeConfig
                    val tok = activeToken
                    if (_uiState.value.isAuthenticated && cfg != null && tok != null) {
                        connectWebSocketLoop(cfg, tok)
                    }
                }
            }
        }
    }

    private fun startSyncPolling() {
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            while (isActive && _uiState.value.isAuthenticated) {
                val res = client.fetchSyncState()
                res.onSuccess { sync ->
                    val latestNotif = sync.notifications.firstOrNull()
                    var triggeredToast: PcNotification? = null
                    var unreadFlag = _uiState.value.hasUnreadAlerts

                    if (latestNotif != null && latestNotif.id != lastNotificationId) {
                        val isFirstLoad = lastNotificationId.isEmpty()
                        lastNotificationId = latestNotif.id
                        if (!isFirstLoad) {
                            triggeredToast = latestNotif
                            if (_uiState.value.selectedTab != RemoteTab.CALLS_ALERTS) {
                                unreadFlag = true
                            }
                        }
                    }

                    if (sync.call.status.equals("ringing", ignoreCase = true)) {
                        startRingFeedback()
                        if (_uiState.value.selectedTab != RemoteTab.CALLS_ALERTS) {
                            unreadFlag = true
                        }
                    } else {
                        stopRingFeedback()
                    }

                    val nextClipboard = if (!isClipboardFocused && sync.clipboard != lastClipboardFromServer) {
                        lastClipboardFromServer = sync.clipboard
                        sync.clipboard
                    } else {
                        _uiState.value.clipboardText
                    }

                    _uiState.update { state ->
                        state.copy(
                            cpu = sync.cpu,
                            ram = sync.ram,
                            battery = sync.battery,
                            plugged = sync.plugged,
                            call = sync.call,
                            notifications = sync.notifications,
                            clipboardText = nextClipboard,
                            hasUnreadAlerts = unreadFlag
                        )
                    }

                    if (triggeredToast != null) {
                        showToastNotification(triggeredToast)
                    }
                }.onFailure { err ->
                    if (err is SecurityException) {
                        lockRemote()
                        _uiState.update { it.copy(loginError = "Session expired on PC. Unlock again.") }
                    }
                }
                delay(2000L)
            }
        }
    }

    private fun showToastNotification(notif: PcNotification) {
        _uiState.update { it.copy(activeToast = notif) }
        toastDismissJob?.cancel()
        toastDismissJob = viewModelScope.launch {
            delay(4500L)
            _uiState.update { it.copy(activeToast = null) }
        }
    }

    fun dismissToastAndOpenAlerts() {
        toastDismissJob?.cancel()
        _uiState.update {
            it.copy(
                activeToast = null,
                selectedTab = RemoteTab.CALLS_ALERTS,
                hasUnreadAlerts = false
            )
        }
    }

    // --- Navigation & Live Screen ---

    fun selectTab(tab: RemoteTab) {
        _uiState.update {
            it.copy(
                selectedTab = tab,
                hasUnreadAlerts = if (tab == RemoteTab.CALLS_ALERTS) false else it.hasUnreadAlerts
            )
        }
    }

    fun toggleScreenView() {
        val nextShow = !_uiState.value.showScreen
        _uiState.update {
            it.copy(
                showScreen = nextShow,
                isFullscreenScreen = if (!nextShow) false else it.isFullscreenScreen,
                screenZoom = 1.0f,
                screenFrame = if (nextShow) it.screenFrame else null,
                footerStatus = if (nextShow) "Live PC screen active" else "Live screen hidden"
            )
        }
        viewModelScope.launch {
            client.toggleScreen(nextShow)
        }
        if (nextShow) {
            startVideoStream()
        } else {
            videoStreamJob?.cancel()
            videoStreamJob = null
        }
    }

    fun setFullscreenScreen(fullscreen: Boolean) {
        if (fullscreen && !_uiState.value.showScreen) {
            toggleScreenView()
        }
        _uiState.update { it.copy(isFullscreenScreen = fullscreen) }
    }

    private fun startVideoStream() {
        videoStreamJob?.cancel()
        videoStreamJob = viewModelScope.launch(Dispatchers.IO) {
            while (isActive && _uiState.value.isAuthenticated && _uiState.value.showScreen) {
                client.streamVideoFeed { bitmap ->
                    _uiState.update { it.copy(screenFrame = bitmap) }
                }
                delay(700L)
            }
        }
    }

    // --- 120Hz WebSocket Trackpad & Gestures ---

    fun sendMoveDelta(dx: Float, dy: Float) {
        if (dx == 0f && dy == 0f) return
        if (!client.sendWsMove(dx, dy)) {
            viewModelScope.launch { client.moveHttp(dx, dy) }
        }
    }

    fun sendScrollDelta(amount: Int) {
        if (amount == 0) return
        if (!client.sendWsScroll(amount)) {
            viewModelScope.launch { client.scrollHttp(amount) }
        }
    }

    fun sendPinchZoom(zoomIn: Boolean) {
        _uiState.update { state ->
            val next = if (zoomIn) (state.screenZoom + 0.15f).coerceAtMost(2.5f)
            else (state.screenZoom - 0.15f).coerceAtLeast(1.0f)
            state.copy(screenZoom = next)
        }
        sendCommand(if (zoomIn) "zoom_in" else "zoom_out")
    }

    fun sendTrackpadClick(cmd: String) {
        vibrateClick(18L)
        if (_uiState.value.isDragging && cmd == "left_click") {
            _uiState.update { it.copy(isDragging = false, footerStatus = "Drag Lock released") }
        }
        if (!client.sendWsCommand(cmd)) {
            sendCommand(cmd)
        }
    }

    fun setSensitivity(value: Float) {
        val clamped = value.coerceIn(0.5f, 5.0f)
        _uiState.update { it.copy(sensitivity = clamped) }
        viewModelScope.launch { prefs.saveSensitivity(clamped) }
    }

    fun setAutoType(enabled: Boolean) {
        _uiState.update { it.copy(autoType = enabled) }
        viewModelScope.launch { prefs.saveAutoType(enabled) }
    }

    fun toggleDragLock() {
        vibrateClick(28L)
        val next = !_uiState.value.isDragging
        _uiState.update {
            it.copy(
                isDragging = next,
                footerStatus = if (next) "Drag Lock active — slide trackpad to drag" else "Drag Lock released"
            )
        }
        if (!client.sendWsCommand("drag_toggle")) {
            sendCommand("drag_toggle")
        }
    }

    // --- Commands, Sliders, Hardware Volume & Text Input ---

    fun sendCommand(cmd: String) {
        if (cmd == "left_click" && _uiState.value.isDragging) {
            _uiState.update { it.copy(isDragging = false) }
        }
        if (client.sendWsCommand(cmd)) {
            _uiState.update { it.copy(footerStatus = "Action: ${cmd.replace('_', ' ')}") }
            return
        }
        viewModelScope.launch {
            val ok = client.sendCommand(cmd)
            if (ok) {
                _uiState.update { it.copy(footerStatus = "Action: ${cmd.replace('_', ' ')}") }
            }
        }
    }

    fun handleHardwareVolumeStep(volumeUp: Boolean): Boolean {
        if (!_uiState.value.isAuthenticated) return false
        val step = if (volumeUp) 6 else -6
        val next = (_uiState.value.volume + step).coerceIn(0, 100)
        onVolumeSliderChange(next)
        _uiState.update { it.copy(footerStatus = "PC Volume: $next%") }
        return true
    }

    fun onSearchTextChange(value: String) {
        _uiState.update { it.copy(searchText = value) }
    }

    fun sendTypedText() {
        val text = _uiState.value.searchText
        if (text.isBlank()) {
            sendCommand("enter")
            return
        }
        _uiState.update { it.copy(searchText = "") }
        viewModelScope.launch {
            val ok = client.typeText(text, pressEnter = true)
            if (ok) {
                _uiState.update { it.copy(footerStatus = "Typed & pressed Enter") }
            }
        }
    }

    fun onPhoneVoiceDictationResult(spokenText: String) {
        val trimmed = spokenText.trim()
        if (trimmed.isEmpty()) return
        _uiState.update { it.copy(searchText = "", isVoiceDictating = false) }
        viewModelScope.launch {
            client.typeText(trimmed, pressEnter = true)
            _uiState.update { it.copy(footerStatus = "Dictated to PC: \"$trimmed\"") }
        }
    }

    fun setVoiceDictating(active: Boolean) {
        _uiState.update {
            it.copy(
                isVoiceDictating = active,
                footerStatus = if (active) "Listening for voice dictation..." else it.footerStatus
            )
        }
    }

    fun fallbackPcVoiceDictate() {
        _uiState.update { it.copy(isVoiceDictating = true, footerStatus = "Listening on PC microphone (5s)...") }
        viewModelScope.launch {
            val res = client.voiceDictateOnPc()
            if (res.ok && res.text.isNotBlank()) {
                client.typeText(res.text, pressEnter = true)
                _uiState.update {
                    it.copy(
                        isVoiceDictating = false,
                        footerStatus = "Dictated via PC Mic: \"${res.text}\""
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isVoiceDictating = false,
                        footerStatus = res.error ?: "Could not hear speech"
                    )
                }
            }
        }
    }

    fun onVolumeSliderChange(value: Int) {
        val clamped = value.coerceIn(0, 100)
        _uiState.update { it.copy(volume = clamped) }
        volumeSliderJob?.cancel()
        volumeSliderJob = viewModelScope.launch {
            delay(70L)
            client.setSlider("volume", clamped)
        }
    }

    fun onBrightnessSliderChange(value: Int) {
        val clamped = value.coerceIn(10, 100)
        _uiState.update { it.copy(brightness = clamped) }
        brightnessSliderJob?.cancel()
        brightnessSliderJob = viewModelScope.launch {
            delay(110L)
            client.setSlider("brightness", clamped)
        }
    }

    // --- Calls & Notifications ---

    fun onDialNumberChange(value: String) {
        _uiState.update { it.copy(dialNumber = value) }
    }

    fun sendCallAction(action: String) {
        val number = if (action == "dial") _uiState.value.dialNumber.trim() else ""
        if (action == "dial" && number.isEmpty()) {
            _uiState.update { it.copy(footerStatus = "Enter a phone number to dial") }
            return
        }
        if (action == "answer" || action == "reject") {
            stopRingFeedback()
            _uiState.update { it.copy(activeToast = null) }
        }
        viewModelScope.launch {
            val res = client.sendCallControl(action, number)
            _uiState.update { state ->
                state.copy(
                    call = res.call ?: state.call,
                    dialNumber = if (action == "dial" && res.ok) "" else state.dialNumber,
                    footerStatus = res.message.ifBlank { "Call action: $action" }
                )
            }
        }
    }

    fun togglePhoneMicStreaming() {
        if (_uiState.value.isPhoneMicLive) {
            stopPhoneMicStreaming()
        } else {
            startPhoneMicStreaming()
        }
    }

    private fun startPhoneMicStreaming() {
        _uiState.update {
            it.copy(
                isPhoneMicLive = true,
                footerStatus = "Live Phone Mic → PC active (16kHz PCM)"
            )
        }
        micStreamer.start(
            scope = viewModelScope,
            onWavChunk = { wavBytes ->
                client.uploadCallAudioChunk(wavBytes)
            },
            onError = { err ->
                _uiState.update {
                    it.copy(isPhoneMicLive = false, footerStatus = err)
                }
            }
        )
    }

    fun stopPhoneMicStreaming() {
        micStreamer.stop()
        _uiState.update {
            it.copy(
                isPhoneMicLive = false,
                footerStatus = "Phone microphone stopped"
            )
        }
    }

    fun triggerTestNotification() {
        viewModelScope.launch {
            val notif = client.sendTestNotification()
            if (notif != null) {
                showToastNotification(notif)
                _uiState.update { it.copy(footerStatus = "Test alert synced from PC") }
            }
        }
    }

    private fun startRingFeedback() {
        if (ringJob?.isActive == true) return
        ringJob = viewModelScope.launch(Dispatchers.IO) {
            val tone = try {
                ToneGenerator(AudioManager.STREAM_NOTIFICATION, 65)
            } catch (_: Exception) {
                null
            }
            try {
                while (isActive) {
                    vibrateClick(200L)
                    try {
                        tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 350)
                    } catch (_: Exception) {
                    }
                    delay(1800L)
                }
            } finally {
                try {
                    tone?.release()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun stopRingFeedback() {
        ringJob?.cancel()
        ringJob = null
    }

    private fun vibrateClick(durationMs: Long) {
        try {
            val ctx = getApplication<Application>()
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(durationMs)
            }
        } catch (_: Exception) {
        }
    }

    // --- Smart Voice Commander, Quick Launch, Clipboard & Power ---

    fun onAiInputChange(value: String) {
        _uiState.update { it.copy(aiInput = value) }
    }

    fun runAiCommand(overrideText: String? = null) {
        val text = (overrideText ?: _uiState.value.aiInput).trim()
        if (text.isEmpty()) return
        _uiState.update {
            it.copy(
                aiInput = "",
                aiReply = "Running: \"$text\"...",
                isAiListening = false
            )
        }
        viewModelScope.launch {
            val res = client.sendAiCommand(text)
            val prefix = if (res.intent.isNotBlank()) "[${res.intent}] " else ""
            _uiState.update {
                it.copy(
                    aiReply = "$prefix${res.reply}",
                    footerStatus = res.reply
                )
            }
        }
    }

    fun setAiListening(active: Boolean) {
        _uiState.update {
            it.copy(
                isAiListening = active,
                aiReply = if (active) "Listening on Android microphone..." else it.aiReply
            )
        }
    }

    fun fallbackPcAiListen() {
        _uiState.update {
            it.copy(
                isAiListening = true,
                aiReply = "Listening via PC microphone (5s)..."
            )
        }
        viewModelScope.launch {
            val res = client.voiceListenOnPc()
            _uiState.update { state ->
                if (res.ok) {
                    state.copy(
                        isAiListening = false,
                        aiReply = "Heard \"${res.heard}\" → ${res.reply}",
                        footerStatus = res.reply
                    )
                } else {
                    state.copy(
                        isAiListening = false,
                        aiReply = res.error ?: "Could not hear voice command"
                    )
                }
            }
        }
    }

    fun launchShortcut(kind: String, target: String, label: String) {
        viewModelScope.launch {
            val openedLabel = client.launchApp(kind, target)
            if (openedLabel != null) {
                _uiState.update { it.copy(footerStatus = "Opened $openedLabel on PC") }
            }
        }
    }

    fun onCustomUrlChange(value: String) {
        _uiState.update { it.copy(customUrlInput = value) }
    }

    fun launchCustomUrl() {
        val target = _uiState.value.customUrlInput.trim()
        if (target.isEmpty()) return
        _uiState.update { it.copy(customUrlInput = "") }
        viewModelScope.launch {
            val opened = client.launchApp("custom", target)
            if (opened != null) {
                _uiState.update { it.copy(footerStatus = "Opening $target on PC") }
            }
        }
    }

    fun onClipboardChange(value: String) {
        _uiState.update { it.copy(clipboardText = value) }
    }

    fun onClipboardFocusChange(focused: Boolean) {
        isClipboardFocused = focused
    }

    fun syncClipboardToPc() {
        val text = _uiState.value.clipboardText
        lastClipboardFromServer = text
        viewModelScope.launch {
            val ok = client.syncClipboard(text)
            _uiState.update {
                it.copy(footerStatus = if (ok) "Clipboard synced to PC ✓" else "Clipboard sync failed")
            }
        }
    }

    fun pastePhoneClipboardToPc() {
        val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val text = cm?.primaryClip?.getItemAt(0)?.coerceToText(getApplication())?.toString().orEmpty()
        if (text.isEmpty()) {
            _uiState.update { it.copy(footerStatus = "Phone clipboard is empty") }
            return
        }
        _uiState.update { it.copy(clipboardText = text) }
        lastClipboardFromServer = text
        viewModelScope.launch {
            val ok = client.syncClipboard(text)
            _uiState.update {
                it.copy(footerStatus = if (ok) "Phone clipboard pushed to PC ✓" else "Clipboard sync failed")
            }
        }
    }

    fun copyClipboardToPhone() {
        val text = _uiState.value.clipboardText
        val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Windrigo Clipboard", text))
        _uiState.update { it.copy(footerStatus = "Copied to phone clipboard ✓") }
    }

    fun clearClipboard() {
        _uiState.update { it.copy(clipboardText = "") }
        lastClipboardFromServer = ""
        viewModelScope.launch {
            client.syncClipboard("")
            _uiState.update { it.copy(footerStatus = "Clipboard cleared") }
        }
    }

    fun requestPowerAction(action: String) {
        if (action == "shutdown" || action == "restart") {
            vibrateClick(30L)
            _uiState.update { it.copy(pendingPowerConfirmation = action) }
        } else {
            executePowerAction(action)
        }
    }

    fun dismissPowerConfirmation() {
        _uiState.update { it.copy(pendingPowerConfirmation = null) }
    }

    fun confirmPendingPowerAction() {
        val action = _uiState.value.pendingPowerConfirmation ?: return
        _uiState.update { it.copy(pendingPowerConfirmation = null) }
        executePowerAction(action)
    }

    private fun executePowerAction(action: String) {
        viewModelScope.launch {
            val res = client.sendPowerAction(action)
            _uiState.update { it.copy(footerStatus = res.message) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        discoveryJob?.cancel()
        stopAuthenticatedLoops()
    }
}
