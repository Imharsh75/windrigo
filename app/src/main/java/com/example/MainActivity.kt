package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.screens.GamepadScreen
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.QrScannerOverlay
import com.example.ui.screens.RemoteHomeScreen
import com.example.ui.theme.WindrigoTheme
import com.example.viewmodel.WindrigoViewModel

private enum class VoiceTarget {
    NONE,
    DICTATION,
    AI_COMMAND
}

class MainActivity : ComponentActivity() {

    private val viewModel: WindrigoViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            WindrigoTheme {
                WindrigoAppRoot(viewModel = viewModel)
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> {
                if (viewModel.handleHardwareVolumeStep(volumeUp = true)) true
                else super.onKeyDown(keyCode, event)
            }
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (viewModel.handleHardwareVolumeStep(volumeUp = false)) true
                else super.onKeyDown(keyCode, event)
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }
}

@Composable
private fun WindrigoAppRoot(
    viewModel: WindrigoViewModel
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var activeVoiceTarget by remember { mutableStateOf(VoiceTarget.NONE) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onAppLifecycleChanged(foreground = true)
                Lifecycle.Event.ON_STOP -> viewModel.onAppLifecycleChanged(foreground = false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.uploadPickedUris(uris)
        }
    }

    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.uploadPickedUris(uris)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.togglePhoneMicStreaming()
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val target = activeVoiceTarget
        activeVoiceTarget = VoiceTarget.NONE
        viewModel.setVoiceDictating(false)
        viewModel.setAiListening(false)

        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()

            if (spoken.isNotEmpty()) {
                when (target) {
                    VoiceTarget.DICTATION -> viewModel.onPhoneVoiceDictationResult(spoken)
                    VoiceTarget.AI_COMMAND -> viewModel.runAiCommand(spoken)
                    VoiceTarget.NONE -> Unit
                }
            }
        }
    }

    fun launchVoiceInput(target: VoiceTarget) {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(
                RecognizerIntent.EXTRA_PROMPT,
                if (target == VoiceTarget.AI_COMMAND) "Speak PC Command..." else "Speak to type on PC..."
            )
        }
        val canHandle = intent.resolveActivity(context.packageManager) != null
        if (canHandle) {
            activeVoiceTarget = target
            if (target == VoiceTarget.DICTATION) {
                viewModel.setVoiceDictating(true)
            } else {
                viewModel.setAiListening(true)
            }
            try {
                speechLauncher.launch(intent)
            } catch (_: Exception) {
                activeVoiceTarget = VoiceTarget.NONE
                if (target == VoiceTarget.DICTATION) {
                    viewModel.fallbackPcVoiceDictate()
                } else {
                    viewModel.fallbackPcAiListen()
                }
            }
        } else {
            if (target == VoiceTarget.DICTATION) {
                viewModel.fallbackPcVoiceDictate()
            } else {
                viewModel.fallbackPcAiListen()
            }
        }
    }

    fun onTogglePhoneMic() {
        if (state.isPhoneMicLive) {
            viewModel.togglePhoneMicStreaming()
            return
        }
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            viewModel.togglePhoneMicStreaming()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun openUsbTetheringSettings() {
        val tetherIntent = Intent("android.settings.TETHER_SETTINGS").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(tetherIntent)
        } catch (_: Exception) {
            try {
                val fallback = Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
            } catch (_: Exception) {
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Crossfade(
            targetState = state.isAuthenticated,
            animationSpec = tween(220),
            label = "authScreenTransition"
        ) { authenticated ->
            if (!authenticated) {
                LoginScreen(
                    state = state,
                    onScanQrClick = viewModel::openQrScanner,
                    onScanWifiClick = viewModel::startWifiDiscovery,
                    onOpenGuideClick = viewModel::openSetupGuide,
                    onCloseGuideClick = viewModel::closeSetupGuide,
                    onConnectSavedProfile = viewModel::connectSavedProfile,
                    onDeleteSavedProfile = viewModel::removeSavedProfile,
                    onSelectDiscoveredPc = viewModel::selectDiscoveredPc,
                    onHostChange = viewModel::onHostChange,
                    onNicknameChange = viewModel::onNicknameChange,
                    onAuthInputModeChange = viewModel::onAuthInputModeChange,
                    onCustomKeyChange = viewModel::onCustomKeyChange,
                    onToggleShowCustomKey = viewModel::onToggleShowCustomKey,
                    onPinChange = viewModel::onPinChange,
                    onProtocolModeChange = viewModel::onProtocolModeChange,
                    onRememberPinChange = viewModel::onRememberPinChange,
                    onAutoReconnectChange = viewModel::onAutoReconnectChange,
                    onUnlockClick = { viewModel.unlockRemote() },
                    onCancelApproval = viewModel::cancelPendingApproval
                )
            } else {
                RemoteHomeScreen(
                    state = state,
                    onSelectTab = viewModel::selectTab,
                    onToggleScreen = viewModel::toggleScreenView,
                    onSetFullscreenScreen = viewModel::setFullscreenScreen,
                    onLockClick = { viewModel.lockRemote(manualLock = true) },
                    onDismissToastToAlerts = viewModel::dismissToastAndOpenAlerts,
                    onMove = viewModel::sendMoveDelta,
                    onScroll = viewModel::sendScrollDelta,
                    onPinchZoom = viewModel::sendPinchZoom,
                    onTrackpadClick = viewModel::sendTrackpadClick,
                    onSensitivityChange = viewModel::setSensitivity,
                    onAutoTypeChange = viewModel::setAutoType,
                    onSearchTextChange = viewModel::onSearchTextChange,
                    onSendSearchText = viewModel::sendTypedText,
                    onVoiceDictateClick = { launchVoiceInput(VoiceTarget.DICTATION) },
                    onToggleDragLock = viewModel::toggleDragLock,
                    onCommand = viewModel::sendCommand,
                    onVolumeChange = viewModel::onVolumeSliderChange,
                    onBrightnessChange = viewModel::onBrightnessSliderChange,
                    onCallAction = viewModel::sendCallAction,
                    onTogglePhoneMic = ::onTogglePhoneMic,
                    onDialNumberChange = viewModel::onDialNumberChange,
                    onTestNotification = viewModel::triggerTestNotification,
                    onAiInputChange = viewModel::onAiInputChange,
                    onRunAiCommand = viewModel::runAiCommand,
                    onAiVoiceClick = { launchVoiceInput(VoiceTarget.AI_COMMAND) },
                    onLaunchShortcut = viewModel::launchShortcut,
                    onCustomUrlChange = viewModel::onCustomUrlChange,
                    onLaunchCustomUrl = viewModel::launchCustomUrl,
                    onClipboardChange = viewModel::onClipboardChange,
                    onClipboardFocusChange = viewModel::onClipboardFocusChange,
                    onPastePhoneClipboard = viewModel::pastePhoneClipboardToPc,
                    onSyncClipboard = viewModel::syncClipboardToPc,
                    onCopyPhoneClipboard = viewModel::copyClipboardToPhone,
                    onClearClipboard = viewModel::clearClipboard,
                    onRequestPowerAction = viewModel::requestPowerAction,
                    onConfirmPowerAction = viewModel::confirmPendingPowerAction,
                    onDismissPowerConfirmation = viewModel::dismissPowerConfirmation,
                    onPickFilesClick = {
                        documentPickerLauncher.launch(arrayOf("*/*"))
                    },
                    onPickMediaClick = {
                        mediaPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                        )
                    },
                    onFileSearchQueryChange = viewModel::onFileSearchQueryChange,
                    onRefreshPcFiles = viewModel::refreshPcFiles,
                    onOpenPcDirectory = viewModel::openPcDirectory,
                    onNavigateUpPcDirectory = viewModel::navigateUpPcDirectory,
                    onNavigateToPcRoots = viewModel::navigateToPcRoots,
                    onDownloadPcFile = viewModel::downloadPcFile,
                    onCancelTransfer = viewModel::cancelTransfer,
                    onClearFinishedTransfers = viewModel::clearFinishedTransfers
                )
            }
        }

        AnimatedVisibility(
            visible = !state.isAuthenticated && state.showQrScanner,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180))
        ) {
            QrScannerOverlay(
                onQrDetected = viewModel::onQrCodeScanned,
                onClose = viewModel::closeQrScanner
            )
        }

        AnimatedVisibility(
            visible = state.isAuthenticated && state.isGamepadActive,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(160))
        ) {
            GamepadScreen(
                state = state,
                onGamepadStateChanged = viewModel::onGamepadStateChanged,
                onToggleLayout = viewModel::setGamepadLayout,
                onToggleLiveStream = viewModel::toggleLiveVideoStream,
                onToggleScaleMode = viewModel::toggleVideoScaleMode,
                onCycleOverlayOpacity = viewModel::cycleGamepadOverlayOpacity,
                onStreamConnected = viewModel::onVideoStreamConnected,
                onStreamError = viewModel::onVideoStreamError,
                onRetryStream = viewModel::retryHardwareVideoStream,
                onExitGamepad = viewModel::exitGamepadMode
            )
        }
    }
}
