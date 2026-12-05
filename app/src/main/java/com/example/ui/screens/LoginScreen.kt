package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pin
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.AuthInputMode
import com.example.data.DiscoveredPc
import com.example.data.ProtocolMode
import com.example.data.SavedPcProfile
import com.example.ui.components.CardHeaderLabel
import com.example.ui.components.GunmetalCard
import com.example.ui.components.MetallicButton
import com.example.ui.components.MetallicButtonStyle
import com.example.ui.components.WindrigoLogo
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChampagneGoldBorder
import com.example.ui.theme.ChampagneGoldTint
import com.example.ui.theme.DangerText
import com.example.ui.theme.GunmetalBottom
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
fun LoginScreen(
    state: WindrigoUiState,
    onScanQrClick: () -> Unit,
    onScanWifiClick: () -> Unit,
    onOpenGuideClick: () -> Unit,
    onCloseGuideClick: () -> Unit,
    onConnectSavedProfile: (SavedPcProfile) -> Unit,
    onDeleteSavedProfile: (String) -> Unit,
    onSelectDiscoveredPc: (DiscoveredPc) -> Unit,
    onHostChange: (String) -> Unit,
    onNicknameChange: (String) -> Unit,
    onAuthInputModeChange: (AuthInputMode) -> Unit,
    onCustomKeyChange: (String) -> Unit,
    onToggleShowCustomKey: () -> Unit,
    onPinChange: (String) -> Unit,
    onProtocolModeChange: (ProtocolMode) -> Unit,
    onRememberPinChange: (Boolean) -> Unit,
    onAutoReconnectChange: (Boolean) -> Unit,
    onUnlockClick: () -> Unit,
    onCancelApproval: () -> Unit
) {
    BackHandler(enabled = state.awaitingPcApproval) {
        onCancelApproval()
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(ObsidianTop, ObsidianBottom)))
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 1. Brand Header + Setup Guide
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    WindrigoLogo(size = 44.dp)
                    Column {
                        Text(
                            text = stringResource(R.string.brand_wordmark),
                            color = ChampagneGold,
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = stringResource(R.string.brand_subtitle_login),
                            color = TextMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
                IconButton(
                    onClick = onOpenGuideClick,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("setup_guide_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.HelpOutline,
                        contentDescription = stringResource(R.string.connect_setup_guide),
                        tint = ChampagneGold
                    )
                }
            }

            // 2. Quick Connection Actions: Scan Wi-Fi primary + Optional Scan QR
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetallicButton(
                    text = if (state.isScanningWifi) {
                        stringResource(R.string.connect_scanning_wifi)
                    } else {
                        stringResource(R.string.connect_quick_scan_wifi)
                    },
                    icon = Icons.Rounded.Radar,
                    onClick = onScanWifiClick,
                    enabled = !state.isScanningWifi,
                    style = MetallicButtonStyle.GOLD,
                    testTag = "scan_wifi_button",
                    modifier = Modifier
                        .weight(1.15f)
                        .height(52.dp)
                )
                MetallicButton(
                    text = stringResource(R.string.connect_quick_scan_qr),
                    icon = Icons.Rounded.QrCodeScanner,
                    onClick = onScanQrClick,
                    style = MetallicButtonStyle.DEFAULT,
                    testTag = "scan_qr_button",
                    modifier = Modifier
                        .weight(0.85f)
                        .height(52.dp)
                )
            }

            // 3. Saved PCs (1-Tap Reconnect)
            if (state.savedProfiles.isNotEmpty()) {
                GunmetalCard(contentPadding = PaddingValues(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CardHeaderLabel(title = stringResource(R.string.connect_saved_pcs_title))
                        Text(
                            text = "${state.savedProfiles.size} saved",
                            color = ChampagneGold,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.savedProfiles.forEach { profile ->
                            SavedPcRow(
                                profile = profile,
                                isConnecting = state.isConnecting && state.hostInput == profile.host,
                                onConnect = { onConnectSavedProfile(profile) },
                                onDelete = { onDeleteSavedProfile(profile.id) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.connect_auto_reconnect),
                            color = TextMuted,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Switch(
                            checked = state.autoReconnect,
                            onCheckedChange = onAutoReconnectChange,
                            modifier = Modifier.testTag("auto_reconnect_switch"),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ObsidianDeep,
                                checkedTrackColor = ChampagneGold,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = ObsidianDeep,
                                uncheckedBorderColor = SubtleBorder
                            )
                        )
                    }
                }
            }

            // 4. Nearby PCs Auto-Discovery Radar Card
            GunmetalCard(contentPadding = PaddingValues(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Wifi,
                            contentDescription = null,
                            tint = if (state.discoveredPcs.isNotEmpty()) StatusLiveGreen else ChampagneGold,
                            modifier = Modifier.size(16.dp)
                        )
                        CardHeaderLabel(title = stringResource(R.string.connect_nearby_pcs_title))
                    }
                    state.localWifiIp?.let { ip ->
                        Text(
                            text = "Wi-Fi: $ip",
                            color = TextMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                AnimatedVisibility(visible = state.isScanningWifi) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        LinearProgressIndicator(
                            progress = { state.scanProgress },
                            color = ChampagneGold,
                            trackColor = ObsidianDeep,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }

                if (state.discoveredPcs.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ObsidianDeep)
                            .border(1.dp, SubtleBorder, RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = if (state.isScanningWifi) {
                                state.scanStatusMessage
                            } else {
                                stringResource(R.string.connect_empty_nearby)
                            },
                            color = TextMuted,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.discoveredPcs.forEach { pc ->
                            val isSelected = state.hostInput.equals(pc.host, ignoreCase = true)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isSelected) ChampagneGoldTint else ObsidianDeep)
                                    .border(
                                        1.dp,
                                        if (isSelected) ChampagneGoldBorder else SubtleBorder,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable { onSelectDiscoveredPc(pc) }
                                    .padding(horizontal = 12.dp, vertical = 11.dp)
                                    .testTag("discovered_pc_${pc.host}"),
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
                                            .size(9.dp)
                                            .clip(CircleShape)
                                            .background(StatusLiveGreen)
                                    )
                                    Column {
                                        Text(
                                            text = pc.host,
                                            color = TextPrimary,
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = "${pc.transportLabel} • ${pc.latencyMs}ms",
                                            color = ChampagneGold,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                                Text(
                                    text = stringResource(R.string.connect_tap_to_select),
                                    color = ChampagneGold,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }
            }

            // 5. Direct Connect & PIN Unlock Card
            GunmetalCard(contentPadding = PaddingValues(16.dp)) {
                CardHeaderLabel(title = stringResource(R.string.connect_manual_title))

                if (state.pairingHint != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = state.pairingHint,
                        color = StatusLiveGreen,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = stringResource(R.string.login_host_label),
                    color = TextMuted,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(bottom = 5.dp)
                )
                OutlinedTextField(
                    value = state.hostInput,
                    onValueChange = onHostChange,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.login_host_hint),
                            color = TextMuted.copy(alpha = 0.6f)
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next
                    ),
                    shape = RoundedCornerShape(12.dp),
                    colors = windrigoInputColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("host_ip_input")
                )

                Spacer(modifier = Modifier.height(10.dp))

                // Smart Protocol selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MetallicButton(
                        text = stringResource(R.string.login_protocol_auto),
                        onClick = { onProtocolModeChange(ProtocolMode.AUTO) },
                        style = if (state.protocolMode == ProtocolMode.AUTO) MetallicButtonStyle.GOLD else MetallicButtonStyle.DEFAULT,
                        compact = true,
                        testTag = "protocol_auto_button",
                        modifier = Modifier.weight(1.25f)
                    )
                    MetallicButton(
                        text = stringResource(R.string.login_protocol_https),
                        onClick = { onProtocolModeChange(ProtocolMode.HTTPS) },
                        style = if (state.protocolMode == ProtocolMode.HTTPS) MetallicButtonStyle.GOLD else MetallicButtonStyle.DEFAULT,
                        compact = true,
                        testTag = "protocol_https_button",
                        modifier = Modifier.weight(1f)
                    )
                    MetallicButton(
                        text = stringResource(R.string.login_protocol_http),
                        onClick = { onProtocolModeChange(ProtocolMode.HTTP) },
                        style = if (state.protocolMode == ProtocolMode.HTTP) MetallicButtonStyle.GOLD else MetallicButtonStyle.DEFAULT,
                        compact = true,
                        testTag = "protocol_http_button",
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Auth Mode Switcher: Custom Access Key (default, no QR) vs Optional 6-Digit PIN
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetallicButton(
                        text = stringResource(R.string.connect_auth_mode_key),
                        icon = Icons.Rounded.Key,
                        onClick = { onAuthInputModeChange(AuthInputMode.CUSTOM_KEY) },
                        style = if (state.authInputMode == AuthInputMode.CUSTOM_KEY) {
                            MetallicButtonStyle.GOLD
                        } else {
                            MetallicButtonStyle.DEFAULT
                        },
                        compact = true,
                        testTag = "auth_mode_custom_key",
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    )
                    MetallicButton(
                        text = stringResource(R.string.connect_auth_mode_pin),
                        icon = Icons.Rounded.Pin,
                        onClick = { onAuthInputModeChange(AuthInputMode.PIN) },
                        style = if (state.authInputMode == AuthInputMode.PIN) {
                            MetallicButtonStyle.GOLD
                        } else {
                            MetallicButtonStyle.DEFAULT
                        },
                        compact = true,
                        testTag = "auth_mode_pin",
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (state.authInputMode == AuthInputMode.CUSTOM_KEY) {
                    Text(
                        text = stringResource(R.string.login_custom_key_label),
                        color = ChampagneGold,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(bottom = 5.dp)
                    )
                    OutlinedTextField(
                        value = state.customKeyInput,
                        onValueChange = onCustomKeyChange,
                        placeholder = {
                            Text(
                                text = stringResource(R.string.login_custom_key_hint),
                                color = TextMuted.copy(alpha = 0.6f)
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                tint = ChampagneGold,
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = onToggleShowCustomKey,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("toggle_custom_key_visibility")
                            ) {
                                Icon(
                                    imageVector = if (state.showCustomKey) {
                                        Icons.Rounded.VisibilityOff
                                    } else {
                                        Icons.Rounded.Visibility
                                    },
                                    contentDescription = stringResource(R.string.cd_toggle_key_visibility),
                                    tint = TextMuted
                                )
                            }
                        },
                        textStyle = TextStyle(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            color = TextPrimary
                        ),
                        singleLine = true,
                        visualTransformation = if (state.showCustomKey) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { onUnlockClick() }),
                        shape = RoundedCornerShape(12.dp),
                        colors = windrigoInputColors(focusedBorder = ChampagneGold),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_key_input")
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.login_custom_key_tip),
                        color = TextMuted,
                        style = MaterialTheme.typography.labelSmall
                    )
                } else {
                    Text(
                        text = stringResource(R.string.login_pin_label),
                        color = ChampagneGold,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 5.dp)
                    )
                    OutlinedTextField(
                        value = state.pinInput,
                        onValueChange = onPinChange,
                        placeholder = {
                            Text(
                                text = stringResource(R.string.login_pin_hint),
                                color = TextMuted.copy(alpha = 0.55f),
                                textAlign = TextAlign.Center,
                                letterSpacing = 6.sp,
                                modifier = Modifier.fillMaxWidth()
                            )
                        },
                        textStyle = TextStyle(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 6.sp,
                            textAlign = TextAlign.Center,
                            color = ChampagneGold
                        ),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.NumberPassword,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { onUnlockClick() }),
                        shape = RoundedCornerShape(12.dp),
                        colors = windrigoInputColors(focusedBorder = ChampagneGold),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pin_input")
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = stringResource(R.string.connect_pc_nickname_label),
                    color = TextMuted,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(bottom = 5.dp)
                )
                OutlinedTextField(
                    value = state.nicknameInput,
                    onValueChange = onNicknameChange,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.connect_pc_nickname_hint),
                            color = TextMuted.copy(alpha = 0.55f),
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = windrigoInputColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pc_nickname_input")
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.connect_remember_pin),
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Switch(
                        checked = state.rememberPin,
                        onCheckedChange = onRememberPinChange,
                        modifier = Modifier.testTag("remember_pin_switch"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = ObsidianDeep,
                            checkedTrackColor = ChampagneGold,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = ObsidianDeep,
                            uncheckedBorderColor = SubtleBorder
                        )
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                if (state.lockoutSecondsRemaining > 0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(StatusAmber.copy(alpha = 0.14f))
                            .border(1.dp, StatusAmber.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("lockout_countdown_banner"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Timer,
                            contentDescription = null,
                            tint = StatusAmber,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = stringResource(R.string.login_lockout_banner, state.lockoutSecondsRemaining),
                            color = StatusAmber,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }

                if (state.isConnecting) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x28E5D0B1))
                            .border(1.dp, ChampagneGold.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                color = ChampagneGold,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.login_connecting),
                                color = ChampagneGold,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                } else {
                    val isLockedOut = state.lockoutSecondsRemaining > 0
                    MetallicButton(
                        text = if (isLockedOut) {
                            stringResource(R.string.login_locked_button, state.lockoutSecondsRemaining)
                        } else {
                            stringResource(R.string.login_unlock_button)
                        },
                        icon = if (isLockedOut) Icons.Rounded.Timer else Icons.Rounded.LockOpen,
                        onClick = onUnlockClick,
                        enabled = !isLockedOut,
                        style = MetallicButtonStyle.GOLD,
                        testTag = "unlock_remote_button",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    )
                }

                if (state.loginError != null && state.lockoutSecondsRemaining == 0) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = state.loginError,
                        color = DangerText,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = stringResource(R.string.login_helper_note),
                    color = TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // First-Time PC Approval Waiting Modal Overlay
        AnimatedVisibility(
            visible = state.awaitingPcApproval,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ObsidianBottom.copy(alpha = 0.88f))
                    .clickable(enabled = true, onClick = {})
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                GunmetalCard(
                    modifier = Modifier
                        .widthIn(max = 400.dp)
                        .fillMaxWidth()
                        .testTag("pc_approval_overlay"),
                    contentPadding = PaddingValues(22.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(ChampagneGoldTint)
                                .border(1.5.dp, ChampagneGoldBorder, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = ChampagneGold,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(56.dp)
                            )
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = ChampagneGold,
                                modifier = Modifier.size(26.dp)
                            )
                        }

                        Text(
                            text = stringResource(R.string.approval_title),
                            color = ChampagneGold,
                            style = MaterialTheme.typography.titleLarge,
                            textAlign = TextAlign.Center
                        )

                        Text(
                            text = stringResource(
                                R.string.approval_subtitle,
                                state.pendingApprovalHost.ifBlank { state.hostInput }
                            ),
                            color = TextPrimary,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center
                        )

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(ObsidianDeep)
                                .border(1.dp, SubtleBorder, RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.approval_device_badge, state.deviceDisplayName),
                                color = TextMuted,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        MetallicButton(
                            text = stringResource(R.string.approval_cancel),
                            onClick = onCancelApproval,
                            style = MetallicButtonStyle.DANGER,
                            testTag = "cancel_approval_button",
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        )
                    }
                }
            }
        }
    }

    if (state.showSetupGuide) {
        AlertDialog(
            onDismissRequest = onCloseGuideClick,
            containerColor = GunmetalBottom,
            titleContentColor = ChampagneGold,
            textContentColor = TextPrimary,
            title = {
                Text(
                    text = stringResource(R.string.guide_title),
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.guide_step_1), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.guide_step_2), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.guide_step_3), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                MetallicButton(
                    text = stringResource(R.string.guide_got_it),
                    onClick = onCloseGuideClick,
                    style = MetallicButtonStyle.GOLD,
                    compact = true,
                    testTag = "guide_close_button"
                )
            }
        )
    }
}

@Composable
private fun SavedPcRow(
    profile: SavedPcProfile,
    isConnecting: Boolean,
    onConnect: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ObsidianDeep)
            .border(BorderStroke(1.dp, SubtleBorder), RoundedCornerShape(12.dp))
            .clickable(onClick = onConnect)
            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 6.dp)
            .testTag("saved_pc_${profile.id}"),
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
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ChampagneGoldTint)
                    .border(1.dp, ChampagneGoldBorder.copy(alpha = 0.5f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Computer,
                    contentDescription = null,
                    tint = ChampagneGold,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column {
                Text(
                    text = profile.name,
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        append(profile.subtitle)
                        if (profile.isTrustedDevice) append(" • Trusted")
                        else if (!profile.rememberedKey.isNullOrBlank()) append(" • Key saved")
                        else if (!profile.rememberedPin.isNullOrBlank()) append(" • PIN saved")
                    },
                    color = if (profile.isTrustedDevice) StatusLiveGreen else TextMuted,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            MetallicButton(
                text = if (isConnecting) "..." else stringResource(R.string.connect_one_tap_connect),
                onClick = onConnect,
                style = MetallicButtonStyle.GOLD,
                compact = true,
                enabled = !isConnecting,
                testTag = "saved_pc_connect_${profile.id}"
            )
            Spacer(modifier = Modifier.width(2.dp))
            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .size(40.dp)
                    .testTag("saved_pc_delete_${profile.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.cd_delete_profile),
                    tint = TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun windrigoInputColors(focusedBorder: Color = ChampagneGold.copy(alpha = 0.7f)) =
    OutlinedTextFieldDefaults.colors(
        focusedContainerColor = ObsidianDeep,
        unfocusedContainerColor = ObsidianDeep,
        focusedBorderColor = focusedBorder,
        unfocusedBorderColor = SubtleBorder,
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary,
        cursorColor = ChampagneGold
    )
