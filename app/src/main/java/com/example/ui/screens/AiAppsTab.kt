package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPasteGo
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.components.CardHeaderLabel
import com.example.ui.components.GunmetalCard
import com.example.ui.components.MetallicButton
import com.example.ui.components.MetallicButtonStyle
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChampagneGoldBorder
import com.example.ui.theme.ChampagneGoldTint
import com.example.ui.theme.GunmetalBottom
import com.example.ui.theme.GunmetalButtonBottom
import com.example.ui.theme.GunmetalButtonTop
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.StatusLiveGreen
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.viewmodel.WindrigoUiState

@Composable
fun AiAppsTab(
    state: WindrigoUiState,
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
    onDismissPowerConfirmation: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Native Android Voice & Smart Commander Card
        GunmetalCard {
            CardHeaderLabel(title = stringResource(R.string.ai_card_title))

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(ObsidianDeep)
                    .border(1.dp, SubtleBorder, RoundedCornerShape(26.dp))
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(
                    onClick = onAiVoiceClick,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("ai_voice_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = stringResource(R.string.cd_ai_voice),
                        tint = if (state.isAiListening) StatusLiveGreen else ChampagneGold
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (state.aiInput.isEmpty()) {
                        Text(
                            text = stringResource(R.string.ai_placeholder),
                            color = TextMuted.copy(alpha = 0.7f),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    BasicTextField(
                        value = state.aiInput,
                        onValueChange = onAiInputChange,
                        singleLine = true,
                        textStyle = TextStyle(color = TextPrimary, fontSize = 14.sp),
                        cursorBrush = SolidColor(ChampagneGold),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { onRunAiCommand(null) }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ai_command_input")
                    )
                }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(ChampagneGoldTint)
                        .border(1.dp, ChampagneGoldBorder, CircleShape)
                        .clickable { onRunAiCommand(null) }
                        .testTag("ai_send_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = stringResource(R.string.cd_send_ai),
                        tint = ChampagneGold,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AiPromptChip(
                    label = stringResource(R.string.chip_spotify_gym),
                    onClick = { onRunAiCommand("Open Spotify and play my gym playlist") }
                )
                AiPromptChip(
                    label = stringResource(R.string.chip_boost_ram),
                    onClick = { onRunAiCommand("Mera system slow lag raha hai, background apps band karde") }
                )
                AiPromptChip(
                    label = stringResource(R.string.chip_search_google),
                    onClick = { onRunAiCommand("Search Python tutorials on Google") }
                )
                AiPromptChip(
                    label = stringResource(R.string.chip_screenshot),
                    onClick = { onRunAiCommand("Take a screenshot") }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ObsidianSurface)
                    .border(1.dp, SubtleBorder, RoundedCornerShape(12.dp))
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .heightIn(min = 44.dp)
                        .background(ChampagneGold)
                )
                Text(
                    text = state.aiReply,
                    color = TextPrimary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }
        }

        // 2. Quick Launch Hub Card (exact keys matching final_windrigo.py WEBSITE_SHORTCUTS & APP_SHORTCUTS)
        GunmetalCard {
            CardHeaderLabel(title = stringResource(R.string.launch_card_title))

            Spacer(modifier = Modifier.height(10.dp))

            val shortcuts = listOf(
                Triple("web", "youtube", "YouTube"),
                Triple("web", "ytmusic", "YT Music"),
                Triple("web", "whatsapp", "WhatsApp"),
                Triple("web", "gmail", "Gmail"),
                Triple("web", "github", "GitHub"),
                Triple("web", "google", "Google"),
                Triple("app", "vscode", "VS Code"),
                Triple("app", "explorer", "Files"),
                Triple("app", "notepad", "Notepad")
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                shortcuts.chunked(3).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowItems.forEach { (kind, target, label) ->
                            MetallicButton(
                                text = label,
                                onClick = { onLaunchShortcut(kind, target, label) },
                                testTag = "launch_${label.lowercase().replace(" ", "_")}",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = state.customUrlInput,
                    onValueChange = onCustomUrlChange,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.launch_placeholder),
                            color = TextMuted.copy(alpha = 0.65f),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go
                    ),
                    keyboardActions = KeyboardActions(onGo = { onLaunchCustomUrl() }),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = ObsidianDeep,
                        unfocusedContainerColor = ObsidianDeep,
                        focusedBorderColor = ChampagneGold.copy(alpha = 0.7f),
                        unfocusedBorderColor = SubtleBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = ChampagneGold
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("custom_url_input")
                )

                MetallicButton(
                    text = stringResource(R.string.btn_open),
                    icon = Icons.Rounded.OpenInNew,
                    onClick = onLaunchCustomUrl,
                    style = MetallicButtonStyle.GOLD,
                    testTag = "launch_custom_button",
                    modifier = Modifier.width(92.dp)
                )
            }
        }

        // 3. Live Bidirectional Clipboard Sync Card
        GunmetalCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CardHeaderLabel(title = stringResource(R.string.clipboard_card_title))
                MetallicButton(
                    text = stringResource(R.string.btn_paste_sync),
                    icon = Icons.Rounded.ContentPasteGo,
                    onClick = onPastePhoneClipboard,
                    style = MetallicButtonStyle.GOLD,
                    compact = true,
                    testTag = "clipboard_paste_sync_button"
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = state.clipboardText,
                onValueChange = onClipboardChange,
                placeholder = {
                    Text(
                        text = stringResource(R.string.clipboard_placeholder),
                        color = TextMuted.copy(alpha = 0.65f),
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                minLines = 3,
                maxLines = 5,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = ObsidianDeep,
                    unfocusedContainerColor = ObsidianDeep,
                    focusedBorderColor = ChampagneGold.copy(alpha = 0.7f),
                    unfocusedBorderColor = SubtleBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = ChampagneGold
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { onClipboardFocusChange(it.isFocused) }
                    .testTag("clipboard_input")
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetallicButton(
                    text = stringResource(R.string.btn_sync_pc),
                    icon = Icons.Rounded.Sync,
                    onClick = onSyncClipboard,
                    style = MetallicButtonStyle.GOLD,
                    testTag = "clipboard_sync_button",
                    modifier = Modifier.weight(1f)
                )
                MetallicButton(
                    text = stringResource(R.string.btn_copy_phone),
                    icon = Icons.Rounded.ContentCopy,
                    onClick = onCopyPhoneClipboard,
                    testTag = "clipboard_copy_button",
                    modifier = Modifier.weight(1f)
                )
                MetallicButton(
                    text = stringResource(R.string.btn_clear),
                    icon = Icons.Rounded.DeleteOutline,
                    onClick = onClearClipboard,
                    testTag = "clipboard_clear_button",
                    modifier = Modifier.weight(0.8f)
                )
            }
        }

        // 4. PC Power Controls Card (wired to /power endpoint with confirmation for Shutdown/Restart)
        GunmetalCard {
            CardHeaderLabel(title = stringResource(R.string.power_card_title))

            Spacer(modifier = Modifier.height(10.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetallicButton(
                        text = stringResource(R.string.btn_power_off),
                        icon = Icons.Rounded.PowerSettingsNew,
                        onClick = { onRequestPowerAction("shutdown") },
                        style = MetallicButtonStyle.DANGER,
                        testTag = "power_shutdown_button",
                        modifier = Modifier.weight(1f)
                    )
                    MetallicButton(
                        text = stringResource(R.string.btn_restart_pc),
                        icon = Icons.Rounded.RestartAlt,
                        onClick = { onRequestPowerAction("restart") },
                        testTag = "power_restart_button",
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetallicButton(
                        text = stringResource(R.string.btn_sleep_mode),
                        icon = Icons.Rounded.DesktopWindows,
                        onClick = { onRequestPowerAction("sleep") },
                        testTag = "power_sleep_button",
                        modifier = Modifier.weight(1f)
                    )
                    MetallicButton(
                        text = stringResource(R.string.btn_lock_screen),
                        icon = Icons.Rounded.Lock,
                        onClick = { onRequestPowerAction("lock") },
                        testTag = "power_lock_button",
                        modifier = Modifier.weight(1f)
                    )
                }
                MetallicButton(
                    text = stringResource(R.string.btn_cancel_shutdown),
                    onClick = { onRequestPowerAction("cancel_shutdown") },
                    testTag = "power_cancel_shutdown_button",
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    state.pendingPowerConfirmation?.let { pendingAction ->
        val isShutdown = pendingAction == "shutdown"
        AlertDialog(
            onDismissRequest = onDismissPowerConfirmation,
            containerColor = GunmetalBottom,
            titleContentColor = ChampagneGold,
            textContentColor = TextPrimary,
            title = {
                Text(
                    text = stringResource(
                        if (isShutdown) R.string.power_confirm_shutdown_title
                        else R.string.power_confirm_restart_title
                    ),
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Text(
                    text = stringResource(
                        if (isShutdown) R.string.power_confirm_shutdown_body
                        else R.string.power_confirm_restart_body
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                MetallicButton(
                    text = stringResource(R.string.action_confirm),
                    onClick = onConfirmPowerAction,
                    style = MetallicButtonStyle.DANGER,
                    compact = true,
                    testTag = "power_confirm_button"
                )
            },
            dismissButton = {
                MetallicButton(
                    text = stringResource(R.string.action_cancel),
                    onClick = onDismissPowerConfirmation,
                    compact = true,
                    testTag = "power_cancel_button"
                )
            }
        )
    }
}

@Composable
private fun AiPromptChip(
    label: String,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(GunmetalButtonTop, GunmetalButtonBottom)))
            .border(BorderStroke(1.dp, ChampagneGoldBorder.copy(alpha = 0.45f)), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Text(
            text = label,
            color = ChampagneGold,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium
        )
    }
}
