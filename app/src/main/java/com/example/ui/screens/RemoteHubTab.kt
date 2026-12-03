package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.components.CardHeaderLabel
import com.example.ui.components.GoldSlider
import com.example.ui.components.GunmetalCard
import com.example.ui.components.MetallicButton
import com.example.ui.components.MetallicButtonStyle
import com.example.ui.components.TrackpadSurface
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChampagneGoldBorder
import com.example.ui.theme.ChampagneGoldTint
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.StatusLiveGreen
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.viewmodel.WindrigoUiState
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun RemoteHubTab(
    state: WindrigoUiState,
    onMove: (Float, Float) -> Unit,
    onScroll: (Int) -> Unit,
    onPinchZoom: (Boolean) -> Unit,
    onTrackpadClick: (String) -> Unit,
    onExpandFullscreen: () -> Unit,
    onSensitivityChange: (Float) -> Unit,
    onAutoTypeChange: (Boolean) -> Unit,
    onSearchTextChange: (String) -> Unit,
    onSendSearchText: () -> Unit,
    onVoiceDictateClick: () -> Unit,
    onToggleDragLock: () -> Unit,
    onCommand: (String) -> Unit,
    onVolumeChange: (Int) -> Unit,
    onBrightnessChange: (Int) -> Unit
) {
    val searchFocusRequester = remember { FocusRequester() }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. 120Hz WebSocket Trackpad + Live Screen Card
        GunmetalCard {
            CardHeaderLabel(
                title = if (state.showScreen) {
                    stringResource(R.string.trackpad_title_live)
                } else {
                    stringResource(R.string.trackpad_title)
                }
            )

            Spacer(modifier = Modifier.height(10.dp))

            TrackpadSurface(
                sensitivity = state.sensitivity,
                showScreen = state.showScreen,
                screenFrame = state.screenFrame,
                screenZoom = state.screenZoom,
                isDragging = state.isDragging,
                onMove = onMove,
                onScroll = onScroll,
                onPinchZoom = onPinchZoom,
                onClickAction = onTrackpadClick,
                onExpandFullscreen = onExpandFullscreen,
                onTapAutoType = {
                    if (state.autoType) {
                        try {
                            searchFocusRequester.requestFocus()
                        } catch (_: Exception) {
                        }
                    }
                }
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "${stringResource(R.string.trackpad_sensitivity)} ${String.format(Locale.US, "%.1fx", state.sensitivity)}",
                    color = TextMuted,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.width(102.dp)
                )
                GoldSlider(
                    value = state.sensitivity,
                    onValueChange = onSensitivityChange,
                    valueRange = 0.5f..5.0f,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sensitivity_slider")
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.trackpad_auto_type),
                        color = if (state.autoType) ChampagneGold else TextMuted,
                        style = MaterialTheme.typography.labelMedium
                    )
                    Switch(
                        checked = state.autoType,
                        onCheckedChange = onAutoTypeChange,
                        modifier = Modifier.testTag("auto_type_switch"),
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

        // 2. Voice & Keyboard Search Capsule
        GunmetalCard(contentPadding = PaddingValues(10.dp)) {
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
                    onClick = onVoiceDictateClick,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("voice_dictate_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = stringResource(R.string.cd_voice_dictate),
                        tint = if (state.isVoiceDictating) StatusLiveGreen else ChampagneGold
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (state.searchText.isEmpty()) {
                        Text(
                            text = stringResource(R.string.search_placeholder),
                            color = TextMuted.copy(alpha = 0.7f),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    BasicTextField(
                        value = state.searchText,
                        onValueChange = onSearchTextChange,
                        singleLine = true,
                        textStyle = TextStyle(color = TextPrimary, fontSize = 14.sp),
                        cursorBrush = SolidColor(ChampagneGold),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { onSendSearchText() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(searchFocusRequester)
                            .testTag("search_text_input")
                    )
                }

                IconButton(
                    onClick = { onCommand("backspace") },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("backspace_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Backspace,
                        contentDescription = stringResource(R.string.cd_backspace),
                        tint = TextMuted
                    )
                }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(ChampagneGoldTint)
                        .border(1.dp, ChampagneGoldBorder, CircleShape)
                        .clickable(onClick = onSendSearchText)
                        .testTag("send_text_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = stringResource(R.string.cd_send_text),
                        tint = ChampagneGold,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }

        // 3. Unified Gunmetal Control Deck (Mouse Row + Dual Sliders + 4x3 Shortcuts)
        GunmetalCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetallicButton(
                    text = stringResource(R.string.btn_left_click),
                    onClick = { onCommand("left_click") },
                    style = MetallicButtonStyle.GOLD,
                    testTag = "left_click_button",
                    modifier = Modifier.weight(1f)
                )
                MetallicButton(
                    text = stringResource(R.string.btn_dbl_click),
                    onClick = { onCommand("double_click") },
                    testTag = "double_click_button",
                    modifier = Modifier.weight(1f)
                )
                MetallicButton(
                    text = if (state.isDragging) stringResource(R.string.btn_dragging) else stringResource(R.string.btn_drag_lock),
                    onClick = onToggleDragLock,
                    style = if (state.isDragging) MetallicButtonStyle.GOLD else MetallicButtonStyle.DEFAULT,
                    testTag = "drag_lock_button",
                    modifier = Modifier.weight(1f)
                )
                MetallicButton(
                    text = stringResource(R.string.btn_right_click),
                    onClick = { onCommand("right_click") },
                    testTag = "right_click_button",
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = null,
                                tint = TextMuted,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.slider_volume),
                                color = TextMuted,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        Text(
                            text = "${state.volume}%",
                            color = ChampagneGold,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    GoldSlider(
                        value = state.volume.toFloat(),
                        onValueChange = { onVolumeChange(it.roundToInt()) },
                        valueRange = 0f..100f,
                        modifier = Modifier.testTag("volume_slider")
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Brightness6,
                                contentDescription = null,
                                tint = TextMuted,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.slider_brightness),
                                color = TextMuted,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        Text(
                            text = "${state.brightness}%",
                            color = ChampagneGold,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    GoldSlider(
                        value = state.brightness.toFloat(),
                        onValueChange = { onBrightnessChange(it.roundToInt()) },
                        valueRange = 10f..100f,
                        modifier = Modifier.testTag("brightness_slider")
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetallicButton(
                        text = stringResource(R.string.btn_play),
                        onClick = { onCommand("space") },
                        style = MetallicButtonStyle.GOLD,
                        testTag = "shortcut_play",
                        modifier = Modifier.weight(1f)
                    )
                    MetallicButton(
                        text = stringResource(R.string.btn_mute),
                        onClick = { onCommand("vol_mute") },
                        testTag = "shortcut_mute",
                        modifier = Modifier.weight(1f)
                    )
                    MetallicButton(
                        text = stringResource(R.string.btn_fullscr),
                        onClick = { onCommand("fullscreen") },
                        testTag = "shortcut_fullscreen",
                        modifier = Modifier.weight(1f)
                    )
                    MetallicButton(
                        text = stringResource(R.string.btn_esc),
                        onClick = { onCommand("esc") },
                        testTag = "shortcut_esc",
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetallicButton(
                        text = stringResource(R.string.btn_prev),
                        onClick = { onCommand("prev_slide") },
                        testTag = "shortcut_prev",
                        modifier = Modifier.weight(1f)
                    )
                    MetallicButton(
                        text = stringResource(R.string.btn_next),
                        onClick = { onCommand("next_slide") },
                        testTag = "shortcut_next",
                        modifier = Modifier.weight(1f)
                    )
                    MetallicButton(
                        text = stringResource(R.string.btn_slide_f5),
                        onClick = { onCommand("f5_slide") },
                        testTag = "shortcut_f5",
                        modifier = Modifier.weight(1f)
                    )
                    MetallicButton(
                        text = stringResource(R.string.btn_alt_tab),
                        onClick = { onCommand("alt_tab") },
                        testTag = "shortcut_alt_tab",
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetallicButton(
                        text = stringResource(R.string.btn_desktop),
                        onClick = { onCommand("show_desktop") },
                        testTag = "shortcut_desktop",
                        modifier = Modifier.weight(1f)
                    )
                    MetallicButton(
                        text = stringResource(R.string.btn_copy),
                        onClick = { onCommand("copy") },
                        testTag = "shortcut_copy",
                        modifier = Modifier.weight(1f)
                    )
                    MetallicButton(
                        text = stringResource(R.string.btn_paste),
                        onClick = { onCommand("paste") },
                        testTag = "shortcut_paste",
                        modifier = Modifier.weight(1f)
                    )
                    MetallicButton(
                        text = stringResource(R.string.btn_alt_f4),
                        onClick = { onCommand("close_win") },
                        style = MetallicButtonStyle.DANGER,
                        testTag = "shortcut_alt_f4",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
