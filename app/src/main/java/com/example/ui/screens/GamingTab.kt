package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ConnectionRouteType
import com.example.data.GamepadLayout
import com.example.data.TrackpadTransport
import com.example.ui.components.GunmetalCard
import com.example.ui.components.MetallicButton
import com.example.ui.components.MetallicButtonStyle
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChampagneGoldBorder
import com.example.ui.theme.ChampagneGoldTint
import com.example.ui.theme.GunmetalBottom
import com.example.ui.theme.GunmetalTop
import com.example.ui.theme.MetallicBorder
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.PlayStationBlue
import com.example.ui.theme.PlayStationBlueBorder
import com.example.ui.theme.PlayStationBlueTint
import com.example.ui.theme.StatusLiveGreen
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.XboxGreen
import com.example.ui.theme.XboxGreenBorder
import com.example.ui.theme.XboxGreenTint
import com.example.viewmodel.WindrigoUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GamingTab(
    state: WindrigoUiState,
    onSelectGamepadLayout: (GamepadLayout) -> Unit,
    onLaunchGamepad: () -> Unit,
    onLaunchStreamAndPlay: () -> Unit,
    onOpenUsbTetheringSettings: () -> Unit
) {
    var showUsbDialog by remember { mutableStateOf(false) }

    val isWiredUsb = state.connectionRoute == ConnectionRouteType.WIRED_USB
    val isXbox = state.gamepadLayout == GamepadLayout.XBOX
    val consoleAccent = if (isXbox) XboxGreen else PlayStationBlue
    val consoleTint = if (isXbox) XboxGreenTint else PlayStationBlueTint
    val consoleBorder = if (isXbox) XboxGreenBorder else PlayStationBlueBorder

    val latencyLabel = when (val t = state.trackpadTransport) {
        is TrackpadTransport.UdpActive -> "${t.latencyMs}ms UDP"
        TrackpadTransport.WebSocketFallback -> "WS Fallback"
        TrackpadTransport.Disconnected -> "Connecting"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("gaming_tab_root"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Connection Mode Banner (Wired USB vs Wi-Fi + Quick USB Tethering Guide)
        ConnectionModeBanner(
            isWiredUsb = isWiredUsb,
            latencyLabel = latencyLabel,
            usbIp = state.pcUsbIp ?: state.usbInterfaceIp,
            onConnectViaUsbClick = { showUsbDialog = true }
        )

        // 2. Console Button Labels Toggle (Xbox Green vs PlayStation Blue)
        GunmetalCard {
            Text(
                text = stringResource(R.string.gaming_layout_title),
                color = ChampagneGold,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ObsidianDeep)
                    .border(1.dp, SubtleBorder, RoundedCornerShape(12.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ConsoleTogglePill(
                    label = stringResource(R.string.gaming_layout_xbox),
                    selected = isXbox,
                    accent = XboxGreen,
                    tint = XboxGreenTint,
                    border = XboxGreenBorder,
                    testTag = "layout_toggle_xbox",
                    onClick = { onSelectGamepadLayout(GamepadLayout.XBOX) },
                    modifier = Modifier.weight(1f)
                )
                ConsoleTogglePill(
                    label = stringResource(R.string.gaming_layout_playstation),
                    selected = !isXbox,
                    accent = PlayStationBlue,
                    tint = PlayStationBlueTint,
                    border = PlayStationBlueBorder,
                    testTag = "layout_toggle_playstation",
                    onClick = { onSelectGamepadLayout(GamepadLayout.PLAYSTATION) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 3. Stream & Play Card (Active Now — Hardware H.264 Video + Translucent Gamepad)
        val streamShape = RoundedCornerShape(18.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(streamShape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            ChampagneGoldTint.copy(alpha = 0.34f),
                            GunmetalBottom
                        )
                    )
                )
                .border(BorderStroke(1.2.dp, ChampagneGoldBorder), streamShape)
                .padding(16.dp)
                .testTag("stream_and_play_card"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(ChampagneGoldTint)
                            .border(1.dp, ChampagneGoldBorder, RoundedCornerShape(13.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CastConnected,
                            contentDescription = null,
                            tint = ChampagneGold,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.gaming_mode_stream_title),
                            color = TextPrimary,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isWiredUsb) {
                                stringResource(R.string.gaming_stream_profile_usb)
                            } else {
                                stringResource(R.string.gaming_stream_profile_wifi)
                            },
                            color = if (isWiredUsb) StatusLiveGreen else ChampagneGold,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(ChampagneGoldTint)
                        .border(1.dp, ChampagneGoldBorder, RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.gaming_mode_stream_badge),
                        color = ChampagneGold,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp
                    )
                }
            }

            Text(
                text = stringResource(R.string.gaming_mode_stream_desc),
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 18.sp
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FeatureChip(label = "Hardware H.264", accent = ChampagneGold)
                FeatureChip(label = "MediaCodec Low-Latency", accent = ChampagneGold)
                FeatureChip(label = "Live Stream Toggle", accent = ChampagneGold)
                FeatureChip(
                    label = if (state.ffmpegReady) "FFmpeg Ready" else "Auto FFmpeg Setup",
                    accent = if (state.ffmpegReady) StatusLiveGreen else ChampagneGold
                )
            }

            Button(
                onClick = onLaunchStreamAndPlay,
                enabled = !state.isStartingGamepad,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ChampagneGold,
                    contentColor = Color(0xFF14110B),
                    disabledContainerColor = ChampagneGold.copy(alpha = 0.45f),
                    disabledContentColor = Color(0xFF14110B)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .testTag("launch_stream_and_play_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.CastConnected,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.gaming_mode_stream_launch),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // 4. Gamepad Mode Card (Controller Only — Ultra-Low Battery / Zero Video Overhead)
        val gamepadShape = RoundedCornerShape(18.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(gamepadShape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            consoleTint.copy(alpha = 0.28f),
                            GunmetalBottom
                        )
                    )
                )
                .border(BorderStroke(1.2.dp, consoleBorder), gamepadShape)
                .padding(16.dp)
                .testTag("gamepad_mode_card"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(consoleTint)
                            .border(1.dp, consoleBorder, RoundedCornerShape(13.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SportsEsports,
                            contentDescription = null,
                            tint = consoleAccent,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.gaming_mode_gamepad_title),
                            color = TextPrimary,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isXbox) "Xbox 360 Layout" else "DualShock 4 Layout",
                            color = consoleAccent,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(consoleTint)
                        .border(1.dp, consoleBorder, RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.gaming_mode_gamepad_badge),
                        color = consoleAccent,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp
                    )
                }
            }

            Text(
                text = stringResource(R.string.gaming_mode_gamepad_desc),
                color = TextMuted,
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 18.sp
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FeatureChip(label = "12B Binary UDP", accent = consoleAccent)
                FeatureChip(label = "60Hz Heartbeat", accent = consoleAccent)
                FeatureChip(label = "Floating Sticks", accent = consoleAccent)
                FeatureChip(label = "Analog L2 / R2", accent = consoleAccent)
            }

            val driverText = when {
                state.gamepadDriverMode.equals("vigembus_x360", ignoreCase = true) ->
                    stringResource(R.string.gaming_driver_xbox360)
                state.gamepadDriverMode.equals("vigembus_ds4", ignoreCase = true) ->
                    stringResource(R.string.gaming_driver_ds4)
                state.gamepadDriverMode.contains("fallback", ignoreCase = true) ->
                    stringResource(R.string.gaming_driver_fallback)
                else -> stringResource(R.string.gaming_driver_idle)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ObsidianDeep.copy(alpha = 0.8f))
                    .border(1.dp, SubtleBorder, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    tint = consoleAccent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = driverText,
                    color = TextPrimary,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            Button(
                onClick = onLaunchGamepad,
                enabled = !state.isStartingGamepad,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = consoleAccent,
                    contentColor = Color(0xFF061108),
                    disabledContainerColor = consoleAccent.copy(alpha = 0.45f),
                    disabledContentColor = Color(0xFF061108)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .testTag("launch_gamepad_button")
            ) {
                if (state.isStartingGamepad) {
                    CircularProgressIndicator(
                        color = Color(0xFF061108),
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.gaming_mode_gamepad_launching),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.gaming_mode_gamepad_launch),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    if (showUsbDialog) {
        AlertDialog(
            onDismissRequest = { showUsbDialog = false },
            containerColor = GunmetalBottom,
            titleContentColor = TextPrimary,
            textContentColor = TextMuted,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Usb,
                    contentDescription = null,
                    tint = StatusLiveGreen,
                    modifier = Modifier.size(28.dp)
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.gaming_usb_dialog_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.gaming_usb_dialog_body),
                    style = MaterialTheme.typography.bodySmall,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showUsbDialog = false
                        onOpenUsbTetheringSettings()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StatusLiveGreen,
                        contentColor = Color(0xFF05140A)
                    ),
                    modifier = Modifier.testTag("open_usb_tethering_settings_button")
                ) {
                    Text(
                        text = stringResource(R.string.gaming_usb_dialog_open_settings),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showUsbDialog = false }) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = TextMuted
                    )
                }
            }
        )
    }
}

@Composable
private fun ConnectionModeBanner(
    isWiredUsb: Boolean,
    latencyLabel: String,
    usbIp: String?,
    onConnectViaUsbClick: () -> Unit
) {
    val bannerShape = RoundedCornerShape(16.dp)
    val accent = if (isWiredUsb) StatusLiveGreen else ChampagneGold
    val border = if (isWiredUsb) StatusLiveGreen.copy(alpha = 0.55f) else MetallicBorder
    val bgTop = if (isWiredUsb) Color(0xFF0E291A) else GunmetalTop

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(bannerShape)
            .background(Brush.verticalGradient(listOf(bgTop, GunmetalBottom)))
            .border(BorderStroke(1.dp, border), bannerShape)
            .padding(14.dp)
            .testTag("gaming_connection_banner"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f))
                        .border(1.dp, accent.copy(alpha = 0.45f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isWiredUsb) Icons.Rounded.Usb else Icons.Rounded.Wifi,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column {
                    Text(
                        text = if (isWiredUsb) {
                            stringResource(R.string.gaming_connection_wired_usb)
                        } else {
                            stringResource(R.string.gaming_connection_wifi)
                        },
                        color = if (isWiredUsb) StatusLiveGreen else TextPrimary,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isWiredUsb && !usbIp.isNullOrBlank()) {
                            "${stringResource(R.string.gaming_connection_wired_sub)} ($usbIp)"
                        } else if (isWiredUsb) {
                            stringResource(R.string.gaming_connection_wired_sub)
                        } else {
                            stringResource(R.string.gaming_connection_wifi_sub)
                        },
                        color = TextMuted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(ObsidianDeep)
                    .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text(
                    text = latencyLabel,
                    color = accent,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (!isWiredUsb) {
            MetallicButton(
                text = stringResource(R.string.gaming_connect_via_usb),
                icon = Icons.Rounded.Usb,
                onClick = onConnectViaUsbClick,
                style = MetallicButtonStyle.ANSWER,
                modifier = Modifier.fillMaxWidth(),
                testTag = "connect_via_usb_button"
            )
        }
    }
}

@Composable
private fun ConsoleTogglePill(
    label: String,
    selected: Boolean,
    accent: Color,
    tint: Color,
    border: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(shape)
            .background(if (selected) tint else Color.Transparent)
            .border(
                width = 1.dp,
                color = if (selected) border else Color.Transparent,
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) accent else TextMuted,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun FeatureChip(
    label: String,
    accent: Color
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(ObsidianDeep.copy(alpha = 0.78f))
            .border(1.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(8.dp))
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            color = TextPrimary.copy(alpha = 0.92f),
            style = MaterialTheme.typography.labelSmall,
            fontSize = 11.sp
        )
    }
}
