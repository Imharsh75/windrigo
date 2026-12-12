package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Monitor
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.PcFileEntry
import com.example.data.RemoteTab
import com.example.data.TrackpadTransport
import com.example.data.TransferStatus
import com.example.ui.components.BatteryMiniShell
import com.example.ui.components.MetallicButton
import com.example.ui.components.MetallicButtonStyle
import com.example.ui.components.TrackpadSurface
import com.example.ui.components.WindrigoLogo
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChampagneGoldBorder
import com.example.ui.theme.ChampagneGoldTint
import com.example.ui.theme.GunmetalBottom
import com.example.ui.theme.GunmetalTop
import com.example.ui.theme.MetallicBorder
import com.example.ui.theme.ObsidianBottom
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianTop
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusLiveGreen
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.viewmodel.WindrigoUiState

@Composable
fun RemoteHomeScreen(
    state: WindrigoUiState,
    onSelectTab: (RemoteTab) -> Unit,
    onToggleScreen: () -> Unit,
    onSetFullscreenScreen: (Boolean) -> Unit,
    onLockClick: () -> Unit,
    onDismissToastToAlerts: () -> Unit,
    onMove: (Float, Float) -> Unit,
    onScroll: (Int) -> Unit,
    onPinchZoom: (Boolean) -> Unit,
    onTrackpadClick: (String) -> Unit,
    onSensitivityChange: (Float) -> Unit,
    onAutoTypeChange: (Boolean) -> Unit,
    onSearchTextChange: (String) -> Unit,
    onSendSearchText: () -> Unit,
    onVoiceDictateClick: () -> Unit,
    onToggleDragLock: () -> Unit,
    onCommand: (String) -> Unit,
    onVolumeChange: (Int) -> Unit,
    onBrightnessChange: (Int) -> Unit,
    onCallAction: (String) -> Unit,
    onTogglePhoneMic: () -> Unit,
    onDialNumberChange: (String) -> Unit,
    onTestNotification: () -> Unit,
    onAiInputChange: (String) -> Unit,
    onRunAiCommand: (String?) -> Unit,
    onAiVoiceClick: () -> Unit,
    onLaunchShortcut: (kind: String, target: String, label: String) -> Unit,
    onCustomUrlChange: (String) -> Unit,
    onLaunchCustomUrl: () -> Unit,
    onClipboardChange: (String) -> Unit,
    onClipboardFocusChange: (Boolean) -> Unit,
    onPastePhoneClipboard: () -> Unit,
    onSyncClipboard: () -> Unit,
    onCopyPhoneClipboard: () -> Unit,
    onClearClipboard: () -> Unit,
    onRequestPowerAction: (String) -> Unit,
    onConfirmPowerAction: () -> Unit,
    onDismissPowerConfirmation: () -> Unit,
    onPickFilesClick: () -> Unit,
    onPickMediaClick: () -> Unit,
    onFileSearchQueryChange: (String) -> Unit,
    onRefreshPcFiles: () -> Unit,
    onOpenPcDirectory: (PcFileEntry) -> Unit,
    onNavigateUpPcDirectory: () -> Boolean,
    onNavigateToPcRoots: () -> Unit,
    onDownloadPcFile: (PcFileEntry) -> Unit,
    onCancelTransfer: (String) -> Unit,
    onClearFinishedTransfers: () -> Unit
) {
    BackHandler(enabled = state.isFullscreenScreen || state.selectedTab != RemoteTab.REMOTE_HUB) {
        when {
            state.isFullscreenScreen -> onSetFullscreenScreen(false)
            state.selectedTab == RemoteTab.FILES && state.currentPcPath.isNotBlank() -> onNavigateUpPcDirectory()
            else -> onSelectTab(RemoteTab.REMOTE_HUB)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(ObsidianTop, ObsidianBottom)))
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 700.dp
            val hasActiveTransfers = state.transfers.any { it.status == TransferStatus.IN_PROGRESS }

            Row(modifier = Modifier.fillMaxSize()) {
                if (useNavigationRail) {
                    AdaptiveNavigationRail(
                        selectedTab = state.selectedTab,
                        hasUnreadAlerts = state.hasUnreadAlerts,
                        hasActiveTransfers = hasActiveTransfers,
                        onSelectTab = onSelectTab
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 620.dp)
                            .fillMaxSize()
                    ) {
                        Spacer(modifier = Modifier.height(6.dp))

                        TopBrandHeader(
                            pcName = state.activePcName,
                            transport = state.trackpadTransport,
                            showScreen = state.showScreen,
                            onToggleScreen = onToggleScreen,
                            onLockClick = onLockClick
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        TelemetryBar(
                            cpu = state.cpu,
                            ram = state.ram,
                            battery = state.battery,
                            plugged = state.plugged
                        )

                        if (!useNavigationRail) {
                            Spacer(modifier = Modifier.height(8.dp))
                            TabSelectorBar(
                                selectedTab = state.selectedTab,
                                hasUnreadAlerts = state.hasUnreadAlerts,
                                hasActiveTransfers = hasActiveTransfers,
                                onSelectTab = onSelectTab
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            when (state.selectedTab) {
                                RemoteTab.REMOTE_HUB -> RemoteHubTab(
                                    state = state,
                                    onMove = onMove,
                                    onScroll = onScroll,
                                    onPinchZoom = onPinchZoom,
                                    onTrackpadClick = onTrackpadClick,
                                    onExpandFullscreen = { onSetFullscreenScreen(true) },
                                    onSensitivityChange = onSensitivityChange,
                                    onAutoTypeChange = onAutoTypeChange,
                                    onSearchTextChange = onSearchTextChange,
                                    onSendSearchText = onSendSearchText,
                                    onVoiceDictateClick = onVoiceDictateClick,
                                    onToggleDragLock = onToggleDragLock,
                                    onCommand = onCommand,
                                    onVolumeChange = onVolumeChange,
                                    onBrightnessChange = onBrightnessChange
                                )

                                RemoteTab.FILES -> FilesTab(
                                    state = state,
                                    onPickFilesClick = onPickFilesClick,
                                    onPickMediaClick = onPickMediaClick,
                                    onSearchQueryChange = onFileSearchQueryChange,
                                    onRefreshPcFiles = onRefreshPcFiles,
                                    onOpenPcDirectory = onOpenPcDirectory,
                                    onNavigateUpPcDirectory = { onNavigateUpPcDirectory() },
                                    onNavigateToPcRoots = onNavigateToPcRoots,
                                    onDownloadPcFile = onDownloadPcFile,
                                    onCancelTransfer = onCancelTransfer,
                                    onClearFinishedTransfers = onClearFinishedTransfers
                                )

                                RemoteTab.CALLS_ALERTS -> CallsAlertsTab(
                                    state = state,
                                    onCallAction = onCallAction,
                                    onTogglePhoneMic = onTogglePhoneMic,
                                    onDialNumberChange = onDialNumberChange,
                                    onTestNotification = onTestNotification
                                )

                                RemoteTab.AI_APPS -> AiAppsTab(
                                    state = state,
                                    onAiInputChange = onAiInputChange,
                                    onRunAiCommand = onRunAiCommand,
                                    onAiVoiceClick = onAiVoiceClick,
                                    onLaunchShortcut = onLaunchShortcut,
                                    onCustomUrlChange = onCustomUrlChange,
                                    onLaunchCustomUrl = onLaunchCustomUrl,
                                    onClipboardChange = onClipboardChange,
                                    onClipboardFocusChange = onClipboardFocusChange,
                                    onPastePhoneClipboard = onPastePhoneClipboard,
                                    onSyncClipboard = onSyncClipboard,
                                    onCopyPhoneClipboard = onCopyPhoneClipboard,
                                    onClearClipboard = onClearClipboard,
                                    onRequestPowerAction = onRequestPowerAction,
                                    onConfirmPowerAction = onConfirmPowerAction,
                                    onDismissPowerConfirmation = onDismissPowerConfirmation
                                )

                                RemoteTab.GAMING -> GamingTab(
                                    state = state,
                                    onSelectGamepadLayout = onSelectGamepadLayout,
                                    onLaunchGamepad = onLaunchGamepad,
                                    onLaunchStreamAndPlay = onLaunchStreamAndPlay,
                                    onOpenUsbTetheringSettings = onOpenUsbTetheringSettings
                                )
                            }

                            Text(
                                text = state.footerStatus.uppercase(),
                                color = TextMuted.copy(alpha = 0.8f),
                                style = MaterialTheme.typography.labelSmall,
                                letterSpacing = 0.8.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }

        // Fullscreen Live Screen + Precision Trackpad Overlay
        AnimatedVisibility(
            visible = state.isFullscreenScreen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            FullscreenScreenOverlay(
                state = state,
                onMove = onMove,
                onScroll = onScroll,
                onPinchZoom = onPinchZoom,
                onTrackpadClick = onTrackpadClick,
                onCommand = onCommand,
                onExitFullscreen = { onSetFullscreenScreen(false) }
            )
        }

        // Sliding Top Windows Notification Toast Banner
        AnimatedVisibility(
            visible = state.activeToast != null,
            enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 540.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            state.activeToast?.let { toast ->
                val toastShape = RoundedCornerShape(16.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(toastShape)
                        .background(Brush.verticalGradient(listOf(GunmetalTop, GunmetalBottom)))
                        .border(BorderStroke(1.dp, ChampagneGoldBorder), toastShape)
                        .clickable(onClick = onDismissToastToAlerts)
                        .padding(horizontal = 14.dp, vertical = 11.dp)
                        .testTag("notification_toast")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = toast.app.uppercase(),
                            color = ChampagneGold,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = toast.time,
                            color = TextMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = toast.title,
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (toast.body.isNotBlank()) {
                        Text(
                            text = toast.body,
                            color = TextMuted,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FullscreenScreenOverlay(
    state: WindrigoUiState,
    onMove: (Float, Float) -> Unit,
    onScroll: (Int) -> Unit,
    onPinchZoom: (Boolean) -> Unit,
    onTrackpadClick: (String) -> Unit,
    onCommand: (String) -> Unit,
    onExitFullscreen: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBottom)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${state.activePcName} • Live Screen",
                color = ChampagneGold,
                style = MaterialTheme.typography.titleSmall
            )
            MetallicButton(
                text = stringResource(R.string.action_close_fullscreen),
                icon = Icons.Rounded.FullscreenExit,
                onClick = onExitFullscreen,
                style = MetallicButtonStyle.GOLD,
                compact = true,
                testTag = "exit_fullscreen_button"
            )
        }

        TrackpadSurface(
            sensitivity = state.sensitivity,
            showScreen = true,
            screenFrame = state.screenFrame,
            screenZoom = state.screenZoom,
            isDragging = state.isDragging,
            onMove = onMove,
            onScroll = onScroll,
            onPinchZoom = onPinchZoom,
            onClickAction = onTrackpadClick,
            onTapAutoType = {},
            height = null,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MetallicButton(
                text = stringResource(R.string.btn_left_click),
                onClick = { onCommand("left_click") },
                style = MetallicButtonStyle.GOLD,
                modifier = Modifier.weight(1f)
            )
            MetallicButton(
                text = stringResource(R.string.btn_right_click),
                onClick = { onCommand("right_click") },
                modifier = Modifier.weight(1f)
            )
            MetallicButton(
                text = stringResource(R.string.btn_esc),
                onClick = { onCommand("esc") },
                modifier = Modifier.weight(0.75f)
            )
        }
    }
}

@Composable
private fun AdaptiveNavigationRail(
    selectedTab: RemoteTab,
    hasUnreadAlerts: Boolean,
    hasActiveTransfers: Boolean,
    onSelectTab: (RemoteTab) -> Unit
) {
    val railColors = NavigationRailItemDefaults.colors(
        selectedIconColor = ChampagneGold,
        selectedTextColor = ChampagneGold,
        indicatorColor = ChampagneGoldTint,
        unselectedIconColor = TextMuted,
        unselectedTextColor = TextMuted
    )
    NavigationRail(
        containerColor = ObsidianDeep,
        contentColor = ChampagneGold,
        modifier = Modifier
            .fillMaxHeight()
            .border(BorderStroke(1.dp, SubtleBorder))
    ) {
        Spacer(modifier = Modifier.height(14.dp))
        NavigationRailItem(
            selected = selectedTab == RemoteTab.REMOTE_HUB,
            onClick = { onSelectTab(RemoteTab.REMOTE_HUB) },
            icon = { Icon(Icons.Rounded.TouchApp, contentDescription = stringResource(R.string.tab_remote_hub)) },
            label = { Text(stringResource(R.string.tab_remote_hub), fontSize = 10.sp) },
            colors = railColors
        )
        NavigationRailItem(
            selected = selectedTab == RemoteTab.FILES,
            onClick = { onSelectTab(RemoteTab.FILES) },
            icon = {
                BadgedBox(
                    badge = {
                        if (hasActiveTransfers) {
                            Badge(containerColor = StatusLiveGreen)
                        }
                    }
                ) {
                    Icon(Icons.Rounded.FolderCopy, contentDescription = stringResource(R.string.tab_files))
                }
            },
            label = { Text(stringResource(R.string.tab_files), fontSize = 10.sp) },
            colors = railColors
        )
        NavigationRailItem(
            selected = selectedTab == RemoteTab.CALLS_ALERTS,
            onClick = { onSelectTab(RemoteTab.CALLS_ALERTS) },
            icon = {
                BadgedBox(
                    badge = {
                        if (hasUnreadAlerts) {
                            Badge(containerColor = ChampagneGold)
                        }
                    }
                ) {
                    Icon(Icons.Rounded.Call, contentDescription = stringResource(R.string.tab_calls_alerts))
                }
            },
            label = { Text(stringResource(R.string.tab_calls_alerts), fontSize = 10.sp) },
            colors = railColors
        )
        NavigationRailItem(
            selected = selectedTab == RemoteTab.AI_APPS,
            onClick = { onSelectTab(RemoteTab.AI_APPS) },
            icon = { Icon(Icons.Rounded.Apps, contentDescription = stringResource(R.string.tab_ai_apps)) },
            label = { Text(stringResource(R.string.tab_ai_apps), fontSize = 10.sp) },
            colors = railColors
        )
    }
}

@Composable
private fun TopBrandHeader(
    pcName: String,
    transport: TrackpadTransport,
    showScreen: Boolean,
    onToggleScreen: () -> Unit,
    onLockClick: () -> Unit
) {
    val dotColor = when (transport) {
        is TrackpadTransport.UdpActive -> StatusLiveGreen
        TrackpadTransport.WebSocketFallback -> ChampagneGold
        TrackpadTransport.Disconnected -> StatusAmber
    }
    val statusText = when (transport) {
        is TrackpadTransport.UdpActive -> stringResource(R.string.brand_subtitle_udp_live, transport.latencyMs)
        TrackpadTransport.WebSocketFallback -> stringResource(R.string.brand_subtitle_ws_fallback)
        TrackpadTransport.Disconnected -> stringResource(R.string.brand_subtitle_reconnecting)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            WindrigoLogo(size = 38.dp)
            Column {
                Text(
                    text = stringResource(R.string.brand_wordmark),
                    color = ChampagneGold,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Text(
                        text = "$pcName • $statusText",
                        color = TextMuted,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MetallicButton(
                text = if (showScreen) {
                    stringResource(R.string.action_hide_screen)
                } else {
                    stringResource(R.string.action_show_screen)
                },
                icon = Icons.Rounded.Monitor,
                onClick = onToggleScreen,
                style = if (showScreen) MetallicButtonStyle.GOLD else MetallicButtonStyle.DEFAULT,
                compact = true,
                testTag = "toggle_screen_button"
            )
            MetallicButton(
                text = stringResource(R.string.action_lock),
                icon = Icons.Rounded.Lock,
                onClick = onLockClick,
                compact = true,
                testTag = "lock_remote_button"
            )
        }
    }
}

@Composable
private fun TelemetryBar(
    cpu: Int,
    ram: Int,
    battery: Int?,
    plugged: Boolean
) {
    val barShape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(barShape)
            .background(ObsidianDeep)
            .border(1.dp, SubtleBorder, barShape)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        StatReadout(label = stringResource(R.string.telemetry_cpu), value = "$cpu%")
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(14.dp)
                .background(SubtleBorder)
        )
        StatReadout(label = stringResource(R.string.telemetry_ram), value = "$ram%")
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(14.dp)
                .background(SubtleBorder)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = stringResource(R.string.telemetry_bat),
                color = TextMuted,
                style = MaterialTheme.typography.labelSmall
            )
            BatteryMiniShell(level = battery, plugged = plugged)
            Text(
                text = if (battery != null) "$battery%" else "AC",
                color = ChampagneGold,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun StatReadout(label: String, value: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = label,
            color = TextMuted,
            style = MaterialTheme.typography.labelSmall
        )
        Text(
            text = value,
            color = ChampagneGold,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun TabSelectorBar(
    selectedTab: RemoteTab,
    hasUnreadAlerts: Boolean,
    hasActiveTransfers: Boolean,
    onSelectTab: (RemoteTab) -> Unit
) {
    val barShape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(barShape)
            .background(Brush.verticalGradient(listOf(GunmetalTop, GunmetalBottom)))
            .border(1.dp, MetallicBorder, barShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        TabPill(
            label = stringResource(R.string.tab_remote_hub),
            selected = selectedTab == RemoteTab.REMOTE_HUB,
            showDot = false,
            dotColor = ChampagneGold,
            testTag = "tab_remote_hub",
            onClick = { onSelectTab(RemoteTab.REMOTE_HUB) },
            modifier = Modifier.weight(1f)
        )
        TabPill(
            label = stringResource(R.string.tab_files),
            selected = selectedTab == RemoteTab.FILES,
            showDot = hasActiveTransfers,
            testTag = "tab_files",
            onClick = { onSelectTab(RemoteTab.FILES) },
            modifier = Modifier.weight(0.85f)
        )
        TabPill(
            label = stringResource(R.string.tab_calls_alerts),
            selected = selectedTab == RemoteTab.CALLS_ALERTS,
            showDot = hasUnreadAlerts,
            dotColor = ChampagneGold,
            testTag = "tab_calls_alerts",
            onClick = { onSelectTab(RemoteTab.CALLS_ALERTS) },
            modifier = Modifier.weight(0.85f)
        )
        TabPill(
            label = stringResource(R.string.tab_ai_apps),
            selected = selectedTab == RemoteTab.AI_APPS,
            showDot = false,
            dotColor = ChampagneGold,
            testTag = "tab_ai_apps",
            onClick = { onSelectTab(RemoteTab.AI_APPS) },
            modifier = Modifier.weight(1.1f)
        )
    }
}

@Composable
private fun TabPill(
    label: String,
    selected: Boolean,
    showDot: Boolean,
    dotColor: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .testTag(testTag)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) ObsidianDeep else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(top = 11.dp, bottom = 7.dp, start = 4.dp, end = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                color = if (selected) ChampagneGold else TextMuted,
                style = MaterialTheme.typography.labelLarge,
                fontSize = 11.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (showDot) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.55f)
                .height(2.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) ChampagneGold else Color.Transparent)
        )
    }
}
