package com.example.viewmodel

import com.example.data.GamepadOverlayOpacity
import com.example.data.StreamPhase
import com.example.data.GamepadLayout
import com.example.data.ConnectionRouteType
import com.example.data.VideoScaleMode
import com.example.data.StreamStatusResult
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AuthInputMode
import com.example.data.CallInfo
import com.example.data.ConnectionConfig
import com.example.data.DeviceIdentity
import com.example.data.DiscoveredPc
import com.example.data.FileTransferItem
import com.example.data.FileTransferManager
import com.example.data.LanDiscoveryEngine
import com.example.data.PcDirectoryListing
import com.example.data.PcFileEntry
import com.example.data.PcNotification
import com.example.data.PhoneMicStreamer
import com.example.data.PreferencesStore
import com.example.data.ProtocolMode
import com.example.data.RemoteTab
import com.example.data.SavedPcProfile
import com.example.data.TrackpadTransport
import com.example.data.TransferDirection
import com.example.data.TransferStatus
import com.example.data.UdpSessionParams
import com.example.data.UdpTrackpadClient
import com.example.data.WindrigoClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class WindrigoUiState(
    val connectionRoute: ConnectionRouteType = ConnectionRouteType.WIFI,
    val ffmpegDownloadProgress: Float = 0f,
    val ffmpegReady: Boolean = false,
    val gamepadDriverMode: String = "vigembus_x360",
    val gamepadLayout: GamepadLayout = GamepadLayout.XBOX,
    val gamepadOverlayOpacity: GamepadOverlayOpacity = GamepadOverlayOpacity.MEDIUM,
    val isStartingGamepad: Boolean = false,
    val isVideoStreamActive: Boolean = false,
    val pcUsbIp: String? = null,
    val streamAuthToken: String = "",
    val streamEncoderLabel: String = "",
    val streamError: String? = null,
    val streamHeight: Int = 720,
    val streamHost: String = "",
    val streamPhase: StreamPhase = StreamPhase.IDLE,
    val streamPort: Int = 5445,
    val streamStatusMessage: String = "",
    val streamWidth: Int = 1280,
    val usbInterfaceIp: String = "",
    val videoScaleMode: VideoScaleMode = VideoScaleMode.FIT,
val isGamepadActive: Boolean = false, 
    val isAuthenticated: Boolean = false,
    val activePcName: String = "Windows PC",
    val activePcEndpoint: String = "",
    val deviceDisplayName: String = "Android Phone",
    val hostInput: String = "",
    val nicknameInput: String = "",
    val authInputMode: AuthInputMode = AuthInputMode.CUSTOM_KEY,
    val customKeyInput: String = "",
    val showCustomKey: Boolean = false,
    val pinInput: String = "",
    val protocolMode: ProtocolMode = ProtocolMode.AUTO,
    val customPort: Int? = null,
    val rememberPin: Boolean = true,
    val autoReconnect: Boolean = true,
    val isConnecting: Boolean = false,
    val awaitingPcApproval: Boolean = false,
    val pendingApprovalHost: String = "",
    val lockoutSecondsRemaining: Int = 0,
    val loginError: String? = null,
    val pairingHint: String? = null,
    val wsConnected: Boolean = false,
    val trackpadTransport: TrackpadTransport = TrackpadTransport.Disconnected,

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

    // Local Wi-Fi File Browser & Transfer (Cached per-directory for instant 0ms opens)
    val currentPcPath: String = "",
    val currentPcPathLabel: String = "This PC",
    val parentPcPath: String? = null,
    val pcFiles: List<PcFileEntry> = emptyList(),
    val fileSearchQuery: String = "",
    val isLoadingFiles: Boolean = false,
    val isRefreshingFiles: Boolean = false,
    val filesError: String? = null,
    val transfers: List<FileTransferItem> = emptyList(),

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
    val footerStatus: String = "WINDRIGO • AUTHENTICATED BINARY UDP TRACKPAD"
)

class WindrigoViewModel(application: Application) : AndroidViewModel(application) {

    private val client = WindrigoClient()
    private val udpClient = UdpTrackpadClient()
    private val prefs = PreferencesStore(application)
    private val discoveryEngine = LanDiscoveryEngine()
    private val fileManager = FileTransferManager(application)
    private val micStreamer = PhoneMicStreamer()

    private val _uiState = MutableStateFlow(WindrigoUiState())
    val uiState: StateFlow<WindrigoUiState> = _uiState.asStateFlow()

    private var deviceIdentity: DeviceIdentity? = null
    private var activeConfig: ConnectionConfig? = null
    private var activeToken: String? = null
    private var activeDeviceToken: String? = null
    private var activeProtocolMode: ProtocolMode = ProtocolMode.AUTO
    private var userManuallyLocked: Boolean = false
    private val isSilentReauthing = AtomicBoolean(false)

    // In-memory directory cache keyed by normalized PC path ("" = top-level roots)
    private val directoryCache = ConcurrentHashMap<String, PcDirectoryListing>()

    private var discoveryJob: Job? = null
    private var approvalPollJob: Job? = null
    private var lockoutTimerJob: Job? = null
    private var browseFilesJob: Job? = null
    private var syncJob: Job? = null
    private var wsReconnectJob: Job? = null
    private var videoStreamJob: Job? = null
    private var gameStreamPollJob: Job? = null
    private var toastDismissJob: Job? = null
    private var ringJob: Job? = null
    private var volumeSliderJob: Job? = null
    private var brightnessSliderJob: Job? = null

    private var lastClipboardFromServer: String = ""
    private var isClipboardFocused: Boolean = false
    private var lastNotificationId: String = ""
    private var inForeground: Boolean = true

    init {
        viewModelScope.launch {
            val identity = prefs.getOrCreateDeviceIdentity()
            deviceIdentity = identity

            val saved = prefs.settingsFlow.first()
            val topProfile = saved.savedProfiles.firstOrNull()
            val usbLocal = discoveryEngine.detectUsbTetheringIpv4()
            _uiState.update {
                it.copy(
                    deviceDisplayName = identity.deviceName,
                    hostInput = saved.lastHost.ifBlank { topProfile?.host.orEmpty() },
                    nicknameInput = topProfile?.name.orEmpty(),
                    authInputMode = topProfile?.preferredAuthMode ?: saved.authInputMode,
                    customKeyInput = topProfile?.rememberedKey.orEmpty(),
                    pinInput = topProfile?.rememberedPin.orEmpty(),
                    protocolMode = saved.protocolMode,
                    sensitivity = saved.sensitivity,
                    autoType = saved.autoType,
                    autoReconnect = saved.autoReconnect,
                    rememberPin = saved.rememberPinDefault,
                    savedProfiles = saved.savedProfiles,
                    gamepadLayout = saved.gamepadLayout,
                    usbInterfaceIp = usbLocal
                )
            }

            if (saved.autoReconnect && topProfile != null && (
                    topProfile.isTrustedDevice ||
                        !topProfile.deviceToken.isNullOrBlank() ||
                        !topProfile.rememberedKey.isNullOrBlank() ||
                        !topProfile.rememberedPin.isNullOrBlank()
                    )
            ) {
                connectSavedProfile(topProfile, silentFailure = true)
            } else {
                startWifiDiscovery()
            }
        }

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

        // Combine UDP & WebSocket health into unified live TrackpadTransport badge
        viewModelScope.launch {
            combine(
                udpClient.udpActive,
                udpClient.latencyMs,
                client.wsConnected
            ) { udpOn, rtt, wsOn ->
                val transport = when {
                    udpOn -> TrackpadTransport.UdpActive(rtt ?: 2)
                    wsOn -> TrackpadTransport.WebSocketFallback
                    else -> TrackpadTransport.Disconnected
                }
                wsOn to transport
            }.collect { (wsOn, transport) ->
                _uiState.update {
                    it.copy(wsConnected = wsOn, trackpadTransport = transport)
                }
            }
        }
    }

    // --- Lifecycle Safety (Prevents background socket leaks & video crashes) ---

    fun onAppLifecycleChanged(foreground: Boolean) {
        inForeground = foreground
        if (!_uiState.value.isAuthenticated) return
        if (foreground) {
            udpClient.resumeHeartbeat()
            if (_uiState.value.showScreen && videoStreamJob?.isActive != true) {
                startVideoStream()
            }
        } else {
            udpClient.pauseHeartbeat()
            videoStreamJob?.cancel()
            videoStreamJob = null
        }
    }

    // --- Discovery, QR Pairing, First-Time PC Approval & Saved Profiles ---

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

        clearLockoutTimer()
        _uiState.update {
            it.copy(
                showQrScanner = false,
                hostInput = parsed.host,
                protocolMode = parsed.protocolMode,
                customPort = parsed.customPort,
                nicknameInput = matchingSaved?.name ?: it.nicknameInput,
                authInputMode = if (parsed.pinFromQr != null) AuthInputMode.PIN else it.authInputMode,
                pinInput = effectivePin,
                loginError = null,
                pairingHint = if (parsed.pinFromQr != null) {
                    "QR paired (${parsed.host}) — requesting authorization..."
                } else {
                    "PC detected (${parsed.host}). Enter your Custom Key or 6-digit PIN."
                }
            )
        }

        if (effectivePin.length >= 4 || matchingSaved?.isTrustedDevice == true || !matchingSaved?.deviceToken.isNullOrBlank()) {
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
        val pinToUse = existing?.rememberedPin ?: _uiState.value.pinInput
        val keyToUse = existing?.rememberedKey ?: _uiState.value.customKeyInput

        _uiState.update {
            it.copy(
                hostInput = pc.host,
                protocolMode = mode,
                customPort = null,
                nicknameInput = existing?.name ?: "PC (${pc.host.substringAfterLast('.')})",
                authInputMode = existing?.preferredAuthMode ?: it.authInputMode,
                customKeyInput = keyToUse,
                pinInput = pinToUse,
                loginError = null,
                pairingHint = "Selected ${pc.host} (${pc.transportLabel})"
            )
        }

        if (existing != null && (
                existing.isTrustedDevice ||
                    !existing.deviceToken.isNullOrBlank() ||
                    !existing.rememberedKey.isNullOrBlank() ||
                    !existing.rememberedPin.isNullOrBlank()
                )
        ) {
            unlockRemote()
        }
    }

    fun connectSavedProfile(profile: SavedPcProfile, silentFailure: Boolean = false) {
        _uiState.update {
            it.copy(
                hostInput = profile.host,
                nicknameInput = profile.name,
                protocolMode = if (profile.useHttps) ProtocolMode.AUTO else ProtocolMode.HTTP,
                customPort = profile.customPort,
                authInputMode = profile.preferredAuthMode,
                customKeyInput = profile.rememberedKey ?: it.customKeyInput,
                pinInput = profile.rememberedPin ?: it.pinInput,
                loginError = null,
                pairingHint = "Connecting to ${profile.name}..."
            )
        }
        if (profile.isTrustedDevice ||
            !profile.deviceToken.isNullOrBlank() ||
            (profile.rememberedKey?.length ?: 0) >= 6 ||
            (profile.rememberedPin?.length ?: 0) >= 4
        ) {
            unlockRemote(
                silentFailure = silentFailure,
                allowTrustedWithoutPin = profile.isTrustedDevice || !profile.deviceToken.isNullOrBlank()
            )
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

    fun onAuthInputModeChange(mode: AuthInputMode) {
        _uiState.update { it.copy(authInputMode = mode, loginError = null) }
    }

    fun onCustomKeyChange(value: String) {
        _uiState.update { it.copy(customKeyInput = value.take(64), loginError = null) }
    }

    fun onToggleShowCustomKey() {
        _uiState.update { it.copy(showCustomKey = !it.showCustomKey) }
    }

    fun onPinChange(value: String) {
        val digitsOnly = value.filter { it.isDigit() }.take(6)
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

    fun cancelPendingApproval() {
        approvalPollJob?.cancel()
        approvalPollJob = null
        _uiState.update {
            it.copy(
                awaitingPcApproval = false,
                pendingApprovalHost = "",
                isConnecting = false,
                pairingHint = null
            )
        }
    }

    private fun startLockoutCountdown(seconds: Int) {
        lockoutTimerJob?.cancel()
        val initial = seconds.coerceAtLeast(1)
        _uiState.update { it.copy(lockoutSecondsRemaining = initial) }
        lockoutTimerJob = viewModelScope.launch {
            var remaining = initial
            while (isActive && remaining > 0) {
                delay(1000L)
                remaining -= 1
                _uiState.update { state ->
                    state.copy(
                        lockoutSecondsRemaining = remaining,
                        loginError = if (remaining == 0) null else state.loginError
                    )
                }
            }
        }
    }

    private fun clearLockoutTimer() {
        lockoutTimerJob?.cancel()
        lockoutTimerJob = null
        _uiState.update { it.copy(lockoutSecondsRemaining = 0) }
    }

    fun unlockRemote(silentFailure: Boolean = false, allowTrustedWithoutPin: Boolean = false) {
        val state = _uiState.value
        val parsed = ConnectionConfig.parseUserInput(state.hostInput, defaultMode = state.protocolMode)
        val authMode = state.authInputMode
        val pin = state.pinInput.trim()
        val customKey = state.customKeyInput.trim()

        if (parsed == null || parsed.host.isBlank()) {
            _uiState.update { it.copy(loginError = "Select a PC or enter your PC local IP address.") }
            return
        }
        val matchingProfile = state.savedProfiles.firstOrNull {
            it.host.equals(parsed.host, ignoreCase = true)
        }
        val storedDeviceToken = matchingProfile?.deviceToken
        val matchingTrusted = matchingProfile?.isTrustedDevice == true || !storedDeviceToken.isNullOrBlank()

        val sendPin: String
        val sendAccessKey: String
        if (authMode == AuthInputMode.CUSTOM_KEY) {
            if (customKey.length < 6 && !allowTrustedWithoutPin && !matchingTrusted) {
                _uiState.update {
                    it.copy(loginError = "Enter your Custom Access Key (6+ characters) set on your PC.")
                }
                return
            }
            sendPin = ""
            sendAccessKey = customKey
        } else {
            if (pin.length < 4 && !allowTrustedWithoutPin && !matchingTrusted) {
                _uiState.update { it.copy(loginError = "Enter the 6-digit pairing PIN shown on your PC.") }
                return
            }
            sendPin = pin
            sendAccessKey = ""
        }

        val resolvedMode = if (state.hostInput.contains("://")) parsed.protocolMode else state.protocolMode
        val resolvedPort = parsed.customPort ?: state.customPort
        val displayName = state.nicknameInput.trim().ifBlank { "PC (${parsed.host.substringAfterLast('.')})" }

        userManuallyLocked = false
        _uiState.update { it.copy(isConnecting = true, loginError = null) }

        viewModelScope.launch {
            val identity = deviceIdentity ?: prefs.getOrCreateDeviceIdentity().also { deviceIdentity = it }
            val result = client.loginSmart(
                host = parsed.host,
                protocolMode = resolvedMode,
                customPort = resolvedPort,
                pin = sendPin,
                identity = identity,
                deviceToken = storedDeviceToken,
                accessKey = sendAccessKey
            )

            when {
                result.ok && result.token != null && result.resolvedConfig != null -> {
                    completeLogin(
                        config = result.resolvedConfig,
                        token = result.token,
                        deviceToken = result.deviceToken ?: storedDeviceToken,
                        udpParams = result.udpParams,
                        identity = identity,
                        displayName = displayName,
                        resolvedMode = resolvedMode,
                        pin = sendPin,
                        accessKey = sendAccessKey,
                        authMode = authMode
                    )
                }
                result.pendingApproval && !result.requestId.isNullOrBlank() && result.resolvedConfig != null -> {
                    clearLockoutTimer()
                    _uiState.update {
                        it.copy(
                            isConnecting = false,
                            awaitingPcApproval = true,
                            pendingApprovalHost = result.resolvedConfig.cleanHost,
                            loginError = null
                        )
                    }
                    startApprovalPolling(
                        config = result.resolvedConfig,
                        requestId = result.requestId,
                        identity = identity,
                        displayName = displayName,
                        resolvedMode = resolvedMode,
                        pin = sendPin
                    )
                }
                result.lockedOut -> {
                    startLockoutCountdown(result.retryAfterSec)
                    _uiState.update {
                        it.copy(
                            isConnecting = false,
                            awaitingPcApproval = false,
                            pairingHint = null,
                            loginError = result.error
                                ?: "Too many wrong attempts. Retry in ${result.retryAfterSec}s or reset from PC tray."
                        )
                    }
                }
                else -> {
                    if (result.revoked) {
                        prefs.clearDeviceTokenForHost(parsed.host)
                    }
                    _uiState.update {
                        it.copy(
                            isConnecting = false,
                            awaitingPcApproval = false,
                            pairingHint = null,
                            loginError = if (silentFailure) null else (result.error ?: "Invalid key or PC unreachable.")
                        )
                    }
                    if (silentFailure) {
                        startWifiDiscovery()
                    }
                }
            }
        }
    }

    private fun startApprovalPolling(
        config: ConnectionConfig,
        requestId: String,
        identity: DeviceIdentity,
        displayName: String,
        resolvedMode: ProtocolMode,
        pin: String
    ) {
        approvalPollJob?.cancel()
        approvalPollJob = viewModelScope.launch {
            val deadline = System.currentTimeMillis() + 65_000L
            while (isActive && System.currentTimeMillis() < deadline) {
                delay(1100L)
                val status = client.pollApprovalStatus(config, requestId, identity)
                when {
                    status.ok && status.token != null -> {
                        completeLogin(
                            config = config,
                            token = status.token,
                            deviceToken = status.deviceToken,
                            udpParams = status.udpParams,
                            identity = identity,
                            displayName = displayName,
                            resolvedMode = resolvedMode,
                            pin = pin,
                            accessKey = "",
                            authMode = AuthInputMode.PIN
                        )
                        return@launch
                    }
                    status.pendingApproval -> continue
                    else -> {
                        _uiState.update {
                            it.copy(
                                awaitingPcApproval = false,
                                pendingApprovalHost = "",
                                loginError = status.error ?: "Approval denied or expired on your PC."
                            )
                        }
                        return@launch
                    }
                }
            }
            _uiState.update {
                it.copy(
                    awaitingPcApproval = false,
                    pendingApprovalHost = "",
                    loginError = "PC approval timed out. Try pairing again."
                )
            }
        }
    }

    private suspend fun completeLogin(
        config: ConnectionConfig,
        token: String,
        deviceToken: String?,
        udpParams: UdpSessionParams?,
        identity: DeviceIdentity,
        displayName: String,
        resolvedMode: ProtocolMode,
        pin: String,
        accessKey: String = "",
        authMode: AuthInputMode = AuthInputMode.CUSTOM_KEY
    ) {
        discoveryJob?.cancel()
        approvalPollJob?.cancel()
        clearLockoutTimer()
        activeConfig = config
        activeToken = token
        activeDeviceToken = deviceToken ?: activeDeviceToken
        activeProtocolMode = resolvedMode
        userManuallyLocked = false

        val existing = _uiState.value.savedProfiles.firstOrNull {
            it.host.equals(config.cleanHost, ignoreCase = true)
        }
        val rememberEnabled = _uiState.value.rememberPin
        val profile = SavedPcProfile(
            id = config.cleanHost,
            name = displayName,
            host = config.cleanHost,
            useHttps = config.useHttps,
            customPort = config.customPort,
            rememberedPin = when {
                !rememberEnabled -> null
                pin.isNotBlank() -> pin
                else -> existing?.rememberedPin
            },
            rememberedKey = when {
                !rememberEnabled -> null
                accessKey.isNotBlank() -> accessKey
                else -> existing?.rememberedKey
            },
            preferredAuthMode = authMode,
            isTrustedDevice = true,
            deviceToken = activeDeviceToken,
            lastConnectedAt = System.currentTimeMillis()
        )
        prefs.saveProfileAndConnection(
            profile = profile,
            protocolMode = resolvedMode,
            rememberPinDefault = rememberEnabled
        )

        vibrateClick(35L)
        _uiState.update {
            it.copy(
                isAuthenticated = true,
                isConnecting = false,
                awaitingPcApproval = false,
                pendingApprovalHost = "",
                activePcName = displayName,
                activePcEndpoint = config.baseUrl,
                hostInput = config.cleanHost,
                loginError = null,
                pairingHint = null,
                footerStatus = "Connected to ${config.baseUrl}"
            )
        }
        startAuthenticatedLoops(config, token, identity.deviceId, udpParams)
        // Pre-warm lightweight O(1) top-level roots in background on Dispatchers.IO so Files tab opens in 0ms
        fetchDirectoryAsync(path = "", silentIfCached = true)
    }

    /**
     * Silently re-authenticates using the persisted trusted `device_token` when a short-lived
     * PC session expires (e.g., PC restarted or idle timeout), without showing QR/PIN screens.
     * Never auto-unlocks if the user explicitly tapped the Lock button.
     */
    private suspend fun attemptSilentReauth(): Boolean {
        if (userManuallyLocked || !_uiState.value.isAuthenticated) return false
        val cfg = activeConfig ?: return false
        val storedToken = activeDeviceToken
        if (storedToken.isNullOrBlank()) return false
        if (!isSilentReauthing.compareAndSet(false, true)) return true

        return try {
            val identity = deviceIdentity ?: prefs.getOrCreateDeviceIdentity().also { deviceIdentity = it }
            val result = client.login(
                config = cfg,
                pin = "",
                identity = identity,
                deviceToken = storedToken
            )
            if (result.ok && result.token != null) {
                activeToken = result.token
                if (!result.deviceToken.isNullOrBlank()) {
                    activeDeviceToken = result.deviceToken
                    val existing = _uiState.value.savedProfiles.firstOrNull {
                        it.host.equals(cfg.cleanHost, ignoreCase = true)
                    }
                    val updatedProfile = (existing ?: SavedPcProfile(
                        id = cfg.cleanHost,
                        name = _uiState.value.activePcName,
                        host = cfg.cleanHost,
                        useHttps = cfg.useHttps,
                        customPort = cfg.customPort
                    )).copy(
                        isTrustedDevice = true,
                        deviceToken = result.deviceToken,
                        lastConnectedAt = System.currentTimeMillis()
                    )
                    prefs.saveProfileAndConnection(
                        profile = updatedProfile,
                        protocolMode = activeProtocolMode,
                        rememberPinDefault = _uiState.value.rememberPin
                    )
                }
                if (result.udpParams != null) {
                    udpClient.start(cfg.cleanHost, result.udpParams)
                }
                connectWebSocketLoop(cfg, result.token, identity.deviceId)
                _uiState.update { it.copy(footerStatus = "Session silently refreshed ✓") }
                true
            } else {
                if (result.revoked) {
                    prefs.clearDeviceTokenForHost(cfg.cleanHost)
                    activeDeviceToken = null
                }
                false
            }
        } catch (_: Exception) {
            false
        } finally {
            isSilentReauthing.set(false)
        }
    }

    fun lockRemote(manualLock: Boolean = true) {
        userManuallyLocked = manualLock
        stopAuthenticatedLoops()
        directoryCache.clear()
        viewModelScope.launch {
            if (wasStreamActive) {
                client.stopVideoStream()
            }
            if (wasGamepadActive) {
                client.stopGamingMode()
            }
            if (_uiState.value.showScreen) {
                client.toggleScreen(false)
            }
            client.logout()
        }
        activeConfig = null
        activeToken = null
        lastWifiHost = null
        lastNotificationId = ""
        lastClipboardFromServer = ""
        _uiState.update {
            it.copy(
                isAuthenticated = false,
                wsConnected = false,
                trackpadTransport = TrackpadTransport.Disconnected,
                showScreen = false,
                isFullscreenScreen = false,
                screenFrame = null,
                isDragging = false,
                isPhoneMicLive = false,
                isGamepadActive = false,
                isStartingGamepad = false,
                connectionRoute = ConnectionRouteType.WIFI,
                pcUsbIp = null,
                gamepadDriverMode = "idle",
                gamepadStatusMessage = null,
                isVideoStreamActive = false,
                streamPhase = StreamPhase.IDLE,
                streamHost = "",
                streamAuthToken = "",
                streamError = null,
                ffmpegDownloadProgress = 0,
                streamStatusMessage = "",
                activeToast = null,
                hasUnreadAlerts = false,
                currentPcPath = "",
                currentPcPathLabel = "This PC",
                parentPcPath = null,
                pcFiles = emptyList(),
                isLoadingFiles = false,
                isRefreshingFiles = false,
                filesError = null,
                transfers = emptyList(),
                pendingPowerConfirmation = null,
                footerStatus = "WINDRIGO • AUTHENTICATED BINARY UDP TRACKPAD"
            )
        }
        startWifiDiscovery()
    }

    private fun startAuthenticatedLoops(
        config: ConnectionConfig,
        token: String,
        deviceId: String,
        udpParams: UdpSessionParams?
    ) {
        // 1. Start ultra-low-latency Binary UDP stream if server advertised UDP parameters
        if (udpParams != null) {
            udpClient.start(config.cleanHost, udpParams)
        } else {
            udpClient.stop()
        }
        // 2. Keep WebSocket alive as automatic seamless fallback + instant command channel
        connectWebSocketLoop(config, token, deviceId)
        // 3. Start telemetry & notification sync
        startSyncPolling()
    }

    private fun stopAuthenticatedLoops() {
        approvalPollJob?.cancel()
        approvalPollJob = null
        browseFilesJob?.cancel()
        browseFilesJob = null
        wsReconnectJob?.cancel()
        wsReconnectJob = null
        syncJob?.cancel()
        syncJob = null
        videoStreamJob?.cancel()
        videoStreamJob = null
        stopRingFeedback()
        stopPhoneMicStreaming()
        udpClient.stop()
        client.cancelAllTransfers()
        client.disconnectWebSocket()
    }

    private fun connectWebSocketLoop(config: ConnectionConfig, token: String, deviceId: String) {
        wsReconnectJob?.cancel()
        client.connectWebSocket(config, token, deviceId) {
            if (_uiState.value.isAuthenticated) {
                wsReconnectJob?.cancel()
                wsReconnectJob = viewModelScope.launch {
                    delay(1400L)
                    val cfg = activeConfig
                    val tok = activeToken
                    if (_uiState.value.isAuthenticated && cfg != null && tok != null) {
                        connectWebSocketLoop(cfg, tok, deviceId)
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

                    // Auto-detect & hot-swap to Wired USB Tethering route when both PC & phone are on USB RNDIS
                    val usbLocal = discoveryEngine.detectUsbTetheringIpv4()
                    val advertisedUsb = sync.usbIp.trim()
                        .takeIf { it.isNotBlank() && WindrigoClient.isPrivateLanHost(it) }
                    val advertisedWifi = sync.wifiIp.trim()
                        .takeIf { it.isNotBlank() && WindrigoClient.isPrivateLanHost(it) }
                    if (advertisedWifi != null) {
                        lastWifiHost = advertisedWifi
                    }

                    var nextRoute = _uiState.value.connectionRoute
                    var routeFooter: String? = null
                    val currentHost = activeConfig?.cleanHost

                    if (usbLocal != null && advertisedUsb != null && discoveryEngine.isHostOnUsbSubnet(advertisedUsb)) {
                        if (currentHost != null && !currentHost.equals(advertisedUsb, ignoreCase = true)) {
                            if (!discoveryEngine.isHostOnUsbSubnet(currentHost)) {
                                lastWifiHost = currentHost
                            }
                            val swapped = client.hotSwapHost(advertisedUsb)
                            if (swapped != null) {
                                activeConfig = swapped
                                udpClient.updateTargetHost(advertisedUsb)
                                val tok = activeToken
                                val devId = deviceIdentity?.deviceId
                                if (tok != null && devId != null) {
                                    connectWebSocketLoop(swapped, tok, devId)
                                }
                                routeFooter = "Switched to Wired USB ($advertisedUsb) • Ultra-Low Latency"
                            }
                        }
                        nextRoute = ConnectionRouteType.WIRED_USB
                    } else if (usbLocal == null && _uiState.value.connectionRoute == ConnectionRouteType.WIRED_USB) {
                        val fallbackWifi = lastWifiHost ?: advertisedWifi
                        if (fallbackWifi != null && currentHost != null && !currentHost.equals(fallbackWifi, ignoreCase = true)) {
                            val swapped = client.hotSwapHost(fallbackWifi)
                            if (swapped != null) {
                                activeConfig = swapped
                                udpClient.updateTargetHost(fallbackWifi)
                                val tok = activeToken
                                val devId = deviceIdentity?.deviceId
                                if (tok != null && devId != null) {
                                    connectWebSocketLoop(swapped, tok, devId)
                                }
                                routeFooter = "USB disconnected • Reverted to Wi-Fi ($fallbackWifi)"
                            }
                        }
                        nextRoute = ConnectionRouteType.WIFI
                    } else {
                        val currentlyOnUsb = currentHost != null && discoveryEngine.isHostOnUsbSubnet(currentHost)
                        nextRoute = if (currentlyOnUsb) ConnectionRouteType.WIRED_USB else ConnectionRouteType.WIFI
                    }

                    val previousRoute = _uiState.value.connectionRoute
                    _uiState.update { state ->
                        state.copy(
                            cpu = sync.cpu,
                            ram = sync.ram,
                            battery = sync.battery,
                            plugged = sync.plugged,
                            call = sync.call,
                            notifications = sync.notifications,
                            clipboardText = nextClipboard,
                            hasUnreadAlerts = unreadFlag,
                            connectionRoute = nextRoute,
                            usbInterfaceIp = usbLocal,
                            pcUsbIp = advertisedUsb,
                            gamepadDriverMode = sync.gamepadDriver,
                            ffmpegReady = sync.ffmpegReady,
                            streamEncoderLabel = if (sync.streamEncoder.isNotBlank() && sync.streamEncoder != "auto") {
                                sync.streamEncoder
                            } else {
                                state.streamEncoderLabel
                            },
                            activePcEndpoint = activeConfig?.baseUrl ?: state.activePcEndpoint,
                            footerStatus = routeFooter ?: state.footerStatus
                        )
                    }

                    // If USB <-> Wi-Fi route switched during an active Stream & Play session, adapt quality & host cleanly
                    if (previousRoute != nextRoute && _uiState.value.isGamepadActive && _uiState.value.isVideoStreamActive) {
                        startHardwareVideoStream()
                    }

                    if (triggeredToast != null) {
                        showToastNotification(triggeredToast)
                    }
                }.onFailure { err ->
                    if (err is SecurityException) {
                        val refreshed = attemptSilentReauth()
                        if (!refreshed) {
                            lockRemote(manualLock = false)
                            _uiState.update {
                                it.copy(loginError = "Trusted session revoked or expired on PC. Pair again.")
                            }
                        }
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
        if (tab == RemoteTab.FILES) {
            val path = _uiState.value.currentPcPath
            val cached = directoryCache[path]
            _uiState.update {
                it.copy(
                    selectedTab = tab,
                    pcFiles = cached?.entries ?: it.pcFiles,
                    currentPcPathLabel = cached?.label ?: it.currentPcPathLabel,
                    parentPcPath = cached?.parentPath ?: it.parentPcPath,
                    isLoadingFiles = cached == null && it.pcFiles.isEmpty(),
                    filesError = null
                )
            }
            // Refresh asynchronously on Dispatchers.IO without blocking tab render
            fetchDirectoryAsync(path = path, silentIfCached = true)
            return
        }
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
        if (nextShow && inForeground) {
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
            while (isActive && _uiState.value.isAuthenticated && _uiState.value.showScreen && inForeground) {
                client.streamVideoFeed { bitmap ->
                    _uiState.update { it.copy(screenFrame = bitmap) }
                }
                delay(700L)
            }
        }
    }

    // --- Fast Cached Local Wi-Fi File Browser & Transfer (Phone ↔ PC) ---

    fun onFileSearchQueryChange(query: String) {
        _uiState.update { it.copy(fileSearchQuery = query) }
    }

    fun openPcDirectory(entry: PcFileEntry) {
        if (!entry.isDirectory || entry.path.isBlank()) return
        navigateToDirectory(targetPath = entry.path, fallbackLabel = entry.name)
    }

    fun navigateUpPcDirectory(): Boolean {
        val state = _uiState.value
        if (state.currentPcPath.isBlank()) return false
        val parent = state.parentPcPath.orEmpty()
        val label = if (parent.isBlank()) "This PC" else parent.substringAfterLast('\\').substringAfterLast('/').ifBlank { parent }
        navigateToDirectory(targetPath = parent, fallbackLabel = label)
        return true
    }

    fun navigateToPcRoots() {
        navigateToDirectory(targetPath = "", fallbackLabel = "This PC")
    }

    private fun navigateToDirectory(targetPath: String, fallbackLabel: String) {
        val cached = directoryCache[targetPath]
        _uiState.update {
            it.copy(
                currentPcPath = targetPath,
                currentPcPathLabel = cached?.label ?: fallbackLabel,
                parentPcPath = cached?.parentPath ?: if (targetPath.isBlank()) null else "",
                pcFiles = cached?.entries ?: emptyList(),
                fileSearchQuery = "",
                isLoadingFiles = cached == null,
                isRefreshingFiles = cached != null,
                filesError = null
            )
        }
        fetchDirectoryAsync(path = targetPath, silentIfCached = true)
    }

    fun refreshPcFiles() {
        fetchDirectoryAsync(path = _uiState.value.currentPcPath, silentIfCached = false)
    }

    private fun fetchDirectoryAsync(path: String, silentIfCached: Boolean) {
        browseFilesJob?.cancel()
        val hasCached = directoryCache.containsKey(path)
        _uiState.update {
            it.copy(
                isLoadingFiles = !hasCached && !silentIfCached || (!hasCached && it.currentPcPath == path && it.pcFiles.isEmpty()),
                isRefreshingFiles = hasCached,
                filesError = null
            )
        }
        browseFilesJob = viewModelScope.launch(Dispatchers.IO) {
            var res = client.browsePcDirectory(path)
            if (res.exceptionOrNull() is SecurityException) {
                if (attemptSilentReauth()) {
                    res = client.browsePcDirectory(path)
                }
            }
            res.onSuccess { listing ->
                directoryCache[path] = listing
                if (_uiState.value.currentPcPath == path) {
                    _uiState.update {
                        it.copy(
                            currentPcPath = listing.path,
                            currentPcPathLabel = listing.label,
                            parentPcPath = listing.parentPath,
                            pcFiles = listing.entries,
                            isLoadingFiles = false,
                            isRefreshingFiles = false,
                            filesError = null
                        )
                    }
                }
            }.onFailure { err ->
                if (_uiState.value.currentPcPath == path) {
                    _uiState.update {
                        it.copy(
                            isLoadingFiles = false,
                            isRefreshingFiles = false,
                            filesError = if (hasCached) null else (err.message ?: "Could not load PC folder.")
                        )
                    }
                }
            }
        }
    }

    fun uploadPickedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val targetDir = _uiState.value.currentPcPath.takeIf { it.isNotBlank() }
        val targetLabel = if (targetDir != null) _uiState.value.currentPcPathLabel else "Downloads"

        uris.forEach { uri ->
            val info = fileManager.inspectPickedUri(uri)
            val transferId = UUID.randomUUID().toString()
            val initialItem = FileTransferItem(
                id = transferId,
                fileName = info.displayName,
                direction = TransferDirection.PHONE_TO_PC,
                bytesTransferred = 0L,
                totalBytes = info.sizeBytes.coerceAtLeast(0L),
                status = TransferStatus.IN_PROGRESS,
                message = "Uploading to PC $targetLabel..."
            )
            _uiState.update { it.copy(transfers = listOf(initialItem) + it.transfers.take(19)) }

            viewModelScope.launch(Dispatchers.IO) {
                val res = client.uploadFileStream(
                    transferId = transferId,
                    fileName = info.displayName,
                    totalBytes = info.sizeBytes,
                    targetDir = targetDir,
                    openStream = { fileManager.openInputStream(uri) },
                    onProgress = { sent, speed ->
                        updateTransfer(transferId) { item ->
                            item.copy(
                                bytesTransferred = sent,
                                totalBytes = if (item.totalBytes <= 0L) sent else item.totalBytes,
                                speedBytesPerSec = speed
                            )
                        }
                    }
                )
                res.onSuccess { (savedName, savedDir) ->
                    updateTransfer(transferId) { item ->
                        item.copy(
                            bytesTransferred = item.totalBytes.coerceAtLeast(item.bytesTransferred),
                            status = TransferStatus.COMPLETED,
                            message = "Saved in PC $savedDir as $savedName"
                        )
                    }
                    _uiState.update { it.copy(footerStatus = "Uploaded $savedName to PC $savedDir ✓") }
                    if (targetDir != null) {
                        directoryCache.remove(targetDir)
                        if (_uiState.value.currentPcPath == targetDir) {
                            fetchDirectoryAsync(targetDir, silentIfCached = true)
                        }
                    }
                }.onFailure { err ->
                    val cancelled = err.message?.contains("cancel", ignoreCase = true) == true
                    updateTransfer(transferId) { item ->
                        item.copy(
                            status = if (cancelled) TransferStatus.CANCELLED else TransferStatus.FAILED,
                            message = if (cancelled) "Cancelled" else (err.message ?: "Upload failed")
                        )
                    }
                }
            }
        }
    }

    fun downloadPcFile(entry: PcFileEntry) {
        if (entry.isDirectory) {
            openPcDirectory(entry)
            return
        }
        val transferId = UUID.randomUUID().toString()
        val initialItem = FileTransferItem(
            id = transferId,
            fileName = entry.name,
            direction = TransferDirection.PC_TO_PHONE,
            bytesTransferred = 0L,
            totalBytes = entry.sizeBytes,
            status = TransferStatus.IN_PROGRESS,
            message = "Downloading to Phone Downloads..."
        )
        _uiState.update { it.copy(transfers = listOf(initialItem) + it.transfers.take(19)) }

        viewModelScope.launch(Dispatchers.IO) {
            val target = fileManager.createDownloadTarget(entry.name)
            if (target == null) {
                updateTransfer(transferId) {
                    it.copy(status = TransferStatus.FAILED, message = "Could not open Phone Downloads folder.")
                }
                return@launch
            }
            val safeTarget = target
            val res = client.downloadFileStream(
                transferId = transferId,
                fileName = entry.name,
                filePath = entry.path,
                expectedBytes = entry.sizeBytes,
                outputStreamProvider = { safeTarget.outputStream },
                onProgress = { received, total, speed ->
                    updateTransfer(transferId) { item ->
                        item.copy(
                            bytesTransferred = received,
                            totalBytes = total.coerceAtLeast(received),
                            speedBytesPerSec = speed
                        )
                    }
                }
            )
            res.onSuccess {
                safeTarget.finish(success = true)
                updateTransfer(transferId) { item ->
                    item.copy(
                        bytesTransferred = item.totalBytes.coerceAtLeast(item.bytesTransferred),
                        status = TransferStatus.COMPLETED,
                        message = "Saved to ${safeTarget.locationLabel}"
                    )
                }
                _uiState.update { it.copy(footerStatus = "Saved ${entry.name} to Phone Downloads ✓") }
            }.onFailure { err ->
                safeTarget.finish(success = false)
                val cancelled = err.message?.contains("cancel", ignoreCase = true) == true
                updateTransfer(transferId) { item ->
                    item.copy(
                        status = if (cancelled) TransferStatus.CANCELLED else TransferStatus.FAILED,
                        message = if (cancelled) "Cancelled" else (err.message ?: "Download failed")
                    )
                }
            }
        }
    }

    fun cancelTransfer(transferId: String) {
        client.cancelTransfer(transferId)
        updateTransfer(transferId) {
            it.copy(status = TransferStatus.CANCELLED, message = "Cancelled")
        }
    }

    fun clearFinishedTransfers() {
        _uiState.update { state ->
            state.copy(transfers = state.transfers.filter { it.status == TransferStatus.IN_PROGRESS })
        }
    }

    private fun updateTransfer(id: String, transform: (FileTransferItem) -> FileTransferItem) {
        _uiState.update { state ->
            state.copy(
                transfers = state.transfers.map { if (it.id == id) transform(it) else it }
            )
        }
    }

    // --- Zero-Lag Binary UDP Trackpad & Seamless WebSocket Fallback ---

    fun sendMoveDelta(dx: Float, dy: Float) {
        if (dx == 0f && dy == 0f) return
        // 1. Primary: O(1) non-blocking binary UDP enqueue
        if (udpClient.enqueueMove(dx, dy)) return
        // 2. Fallback: WebSocket (never spawn an HTTP POST flood per pixel!)
        client.sendWsMove(dx, dy)
    }

    fun sendScrollDelta(amount: Int) {
        if (amount == 0) return
        if (udpClient.sendScroll(amount)) return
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
        val cmd = if (zoomIn) "zoom_in" else "zoom_out"
        if (!udpClient.sendCommand(cmd)) {
            sendCommand(cmd)
        }
    }

    fun sendTrackpadClick(cmd: String) {
        vibrateClick(18L)
        if (_uiState.value.isDragging && cmd == "left_click") {
            _uiState.update { it.copy(isDragging = false, footerStatus = "Drag Lock released") }
        }
        if (udpClient.sendCommand(cmd)) return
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
        if (!udpClient.sendCommand("drag_toggle") && !client.sendWsCommand("drag_toggle")) {
            sendCommand("drag_toggle")
        }
    }

    // --- Commands, Sliders, Hardware Volume & Text Input ---

    fun sendCommand(cmd: String) {
        if (cmd == "left_click" && _uiState.value.isDragging) {
            _uiState.update { it.copy(isDragging = false) }
        }
        if (udpClient.sendCommand(cmd) || client.sendWsCommand(cmd)) {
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

    // --- Gaming Mode (Landscape Multi-Touch Gamepad + Wired USB Route) ---

    fun setGamepadLayout(layout: GamepadLayout) {
        vibrateClick(20L)
        _uiState.update { it.copy(gamepadLayout = layout) }
        viewModelScope.launch {
            prefs.saveGamepadLayout(layout)
            if (_uiState.value.isGamepadActive) {
                udpClient.startGamepadHeartbeat(layout)
                val res = client.startGamingMode(layout)
                if (res.ok) {
                    _uiState.update {
                        it.copy(
                            gamepadDriverMode = res.driverMode,
                            gamepadStatusMessage = res.message
                        )
                    }
                }
            }
        }
    }

    fun enterGamepadMode(startStream: Boolean = false) {
        if (_uiState.value.isGamepadActive || _uiState.value.isStartingGamepad) return
        val layout = _uiState.value.gamepadLayout
        vibrateClick(30L)
        _uiState.update {
            it.copy(
                isStartingGamepad = true,
                gamepadStatusMessage = null,
                isVideoStreamActive = startStream,
                streamPhase = if (startStream) StreamPhase.STARTING else StreamPhase.IDLE,
                streamError = null
            )
        }

        viewModelScope.launch {
            val res = client.startGamingMode(layout)
            udpClient.startGamepadHeartbeat(layout)
            _uiState.update {
                it.copy(
                    isStartingGamepad = false,
                    isGamepadActive = true,
                    gamepadDriverMode = if (res.ok) res.driverMode else "udp_direct",
                    gamepadStatusMessage = res.message,
                    footerStatus = if (startStream) {
                        "Stream & Play Active"
                    } else if (res.ok) {
                        "Gamepad Active (${res.driverMode})"
                    } else {
                        "Gamepad UDP Stream Active"
                    }
                )
            }
            if (startStream) {
                startHardwareVideoStream()
            }
        }
    }

    fun enterStreamAndPlayMode() {
        enterGamepadMode(startStream = true)
    }

    fun toggleLiveVideoStream() {
        if (!_uiState.value.isGamepadActive) return
        vibrateClick(20L)
        if (_uiState.value.isVideoStreamActive) {
            stopHardwareVideoStream()
        } else {
            startHardwareVideoStream()
        }
    }

    fun retryHardwareVideoStream() {
        if (!_uiState.value.isGamepadActive) return
        vibrateClick(20L)
        startHardwareVideoStream()
    }

    fun toggleVideoScaleMode() {
        vibrateClick(15L)
        _uiState.update { state ->
            state.copy(
                videoScaleMode = if (state.videoScaleMode == VideoScaleMode.FIT) {
                    VideoScaleMode.FILL
                } else {
                    VideoScaleMode.FIT
                }
            )
        }
    }

    fun cycleGamepadOverlayOpacity() {
        vibrateClick(15L)
        _uiState.update { state ->
            state.copy(gamepadOverlayOpacity = state.gamepadOverlayOpacity.next())
        }
    }

    fun onVideoStreamConnected(width: Int, height: Int) {
        _uiState.update { state ->
            if (!state.isVideoStreamActive) state
            else state.copy(
                streamWidth = width,
                streamHeight = height,
                streamPhase = StreamPhase.STREAMING,
                streamError = null
            )
        }
    }

    fun onVideoStreamError(message: String) {
        _uiState.update { state ->
            if (!state.isVideoStreamActive) state
            else state.copy(
                streamPhase = StreamPhase.ERROR,
                streamError = message
            )
        }
    }

    private fun startHardwareVideoStream() {
        gameStreamPollJob?.cancel()
        gameStreamPollJob = null
        val route = if (_uiState.value.connectionRoute == ConnectionRouteType.WIRED_USB) "usb" else "wifi"
        val host = client.activeStreamHost().orEmpty()
        val token = client.activeSessionToken().orEmpty()

        _uiState.update {
            it.copy(
                isVideoStreamActive = true,
                streamPhase = StreamPhase.STARTING,
                streamHost = host,
                streamAuthToken = token,
                streamError = null,
                streamStatusMessage = "Starting hardware H.264 stream ($route)..."
            )
        }

        gameStreamPollJob = viewModelScope.launch {
            val initial = client.startVideoStream(route)
            applyStreamStatusResult(initial)

            if (initial.status == "downloading" || initial.status == "starting") {
                while (isActive && _uiState.value.isGamepadActive && _uiState.value.isVideoStreamActive) {
                    delay(650L)
                    val polled = client.fetchVideoStreamStatus()
                    applyStreamStatusResult(polled)
                    if (polled.status == "streaming" || polled.status == "error" || polled.status == "idle") {
                        break
                    }
                }
            }
        }
    }

    private fun applyStreamStatusResult(res: StreamStatusResult) {
        val phase = when (res.status) {
            "downloading" -> StreamPhase.DOWNLOADING_FFMPEG
            "starting" -> StreamPhase.STARTING
            "streaming" -> StreamPhase.STREAMING
            "error" -> StreamPhase.ERROR
            else -> if (res.ok) StreamPhase.IDLE else StreamPhase.ERROR
        }
        _uiState.update { state ->
            if (!state.isVideoStreamActive) state
            else state.copy(
                streamPhase = phase,
                streamHost = client.activeStreamHost().orEmpty(),
                streamPort = res.port,
                streamAuthToken = client.activeSessionToken().orEmpty(),
                streamWidth = res.width,
                streamHeight = res.height,
                streamFps = res.fps,
                streamEncoderLabel = res.encoder,
                ffmpegReady = res.ffmpegReady,
                ffmpegDownloadProgress = res.downloadProgress,
                streamStatusMessage = res.message,
                streamError = if (phase == StreamPhase.ERROR) {
                    res.error.ifBlank { res.message.ifBlank { "Unable to start PC video stream." } }
                } else {
                    null
                }
            )
        }
    }

    private fun stopHardwareVideoStream() {
        gameStreamPollJob?.cancel()
        gameStreamPollJob = null
        _uiState.update {
            it.copy(
                isVideoStreamActive = false,
                streamPhase = StreamPhase.IDLE,
                streamError = null,
                streamStatusMessage = ""
            )
        }
        viewModelScope.launch {
            client.stopVideoStream()
        }
    }

    fun exitGamepadMode() {
        if (!_uiState.value.isGamepadActive) return
        vibrateClick(20L)
        val wasStreaming = _uiState.value.isVideoStreamActive
        gameStreamPollJob?.cancel()
        gameStreamPollJob = null
        udpClient.stopGamepadHeartbeat()
        _uiState.update {
            it.copy(
                isGamepadActive = false,
                isStartingGamepad = false,
                isVideoStreamActive = false,
                streamPhase = StreamPhase.IDLE,
                streamError = null,
                streamStatusMessage = "",
                footerStatus = "Gamepad session closed"
            )
        }
        viewModelScope.launch {
            if (wasStreaming) {
                client.stopVideoStream()
            }
            client.stopGamingMode()
        }
    }

    fun onGamepadStateChanged(state: GamepadState) {
        if (!_uiState.value.isGamepadActive) return
        udpClient.sendGamepadState(_uiState.value.gamepadLayout, state)
    }

    fun refreshUsbRouteStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            val usbLocal = discoveryEngine.detectUsbTetheringIpv4()
            val currentHost = activeConfig?.cleanHost
            val onUsb = currentHost != null && discoveryEngine.isHostOnUsbSubnet(currentHost)
            _uiState.update { state ->
                state.copy(
                    usbInterfaceIp = usbLocal,
                    connectionRoute = if (onUsb) ConnectionRouteType.WIRED_USB else state.connectionRoute
                )
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        discoveryJob?.cancel()
        lockoutTimerJob?.cancel()
        stopAuthenticatedLoops()
        udpClient.shutdown()
    }
}
