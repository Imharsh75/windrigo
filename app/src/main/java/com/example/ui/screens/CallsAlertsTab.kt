package com.example.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.components.CardHeaderLabel
import com.example.ui.components.GunmetalCard
import com.example.ui.components.MetallicButton
import com.example.ui.components.MetallicButtonStyle
import com.example.ui.theme.CallAnswerBorder
import com.example.ui.theme.CallAnswerText
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.viewmodel.WindrigoUiState
import java.util.Locale

@Composable
fun CallsAlertsTab(
    state: WindrigoUiState,
    onCallAction: (String) -> Unit,
    onTogglePhoneMic: () -> Unit,
    onDialNumberChange: (String) -> Unit,
    onTestNotification: () -> Unit
) {
    val isRinging = state.call.status.equals("ringing", ignoreCase = true)
    val isConnected = state.call.status.equals("connected", ignoreCase = true)

    val ringPulse = rememberInfiniteTransition(label = "ringPulse")
    val ringBorderAlpha by ringPulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(650),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ringBorderAlpha"
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Hands-Free Call Deck Card
        GunmetalCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CardHeaderLabel(title = stringResource(R.string.calls_card_title))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MetallicButton(
                        text = stringResource(R.string.btn_demo_ring),
                        onClick = { onCallAction("simulate_ring") },
                        compact = true,
                        testTag = "demo_ring_button"
                    )
                    MetallicButton(
                        text = stringResource(R.string.btn_link_phone),
                        onClick = { onCallAction("open_phonelink") },
                        compact = true,
                        testTag = "link_phone_button"
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            val badgeBg = when {
                isRinging -> Color(0x38E5D0B1)
                isConnected -> Color(0x3310B981)
                else -> Color(0x1AFFFFFF)
            }
            val badgeTextColor = when {
                isRinging -> ChampagneGold
                isConnected -> CallAnswerText
                else -> TextMuted
            }
            val deckBorderColor = when {
                isRinging -> ChampagneGold.copy(alpha = ringBorderAlpha)
                isConnected -> CallAnswerBorder
                else -> SubtleBorder
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ObsidianDeep)
                    .border(if (isRinging) 1.5.dp else 1.dp, deckBorderColor, RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = state.call.app,
                    color = TextMuted,
                    style = MaterialTheme.typography.labelSmall
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = state.call.caller,
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = state.call.status.uppercase(Locale.US),
                    color = badgeTextColor,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(badgeBg)
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetallicButton(
                    text = stringResource(R.string.btn_answer),
                    icon = Icons.Rounded.Call,
                    onClick = { onCallAction("answer") },
                    style = MetallicButtonStyle.ANSWER,
                    testTag = "call_answer_button",
                    modifier = Modifier.weight(1f)
                )
                MetallicButton(
                    text = stringResource(R.string.btn_reject_end),
                    icon = Icons.Rounded.CallEnd,
                    onClick = { onCallAction("reject") },
                    style = MetallicButtonStyle.DANGER,
                    testTag = "call_reject_button",
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetallicButton(
                    text = if (state.call.muted) stringResource(R.string.btn_unmute) else stringResource(R.string.btn_mic_mute),
                    icon = if (state.call.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                    onClick = { onCallAction("mute_mic") },
                    style = if (state.call.muted) MetallicButtonStyle.GOLD else MetallicButtonStyle.DEFAULT,
                    testTag = "call_mute_button",
                    modifier = Modifier.weight(1f)
                )
                MetallicButton(
                    text = stringResource(R.string.btn_speaker),
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    onClick = { onCallAction("speaker_boost") },
                    testTag = "call_speaker_button",
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetallicButton(
                    text = if (state.isPhoneMicLive) {
                        stringResource(R.string.btn_stop_mic)
                    } else {
                        stringResource(R.string.btn_talk_phone_mic)
                    },
                    icon = Icons.Rounded.PhoneInTalk,
                    onClick = onTogglePhoneMic,
                    style = if (state.isPhoneMicLive) MetallicButtonStyle.DANGER else MetallicButtonStyle.GOLD,
                    testTag = "phone_mic_stream_button",
                    modifier = Modifier.weight(1.25f)
                )
                MetallicButton(
                    text = stringResource(R.string.btn_audio_to_phone),
                    onClick = { onCallAction("audio_to_phone") },
                    testTag = "audio_to_phone_button",
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = state.dialNumber,
                    onValueChange = onDialNumberChange,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.dial_placeholder),
                            color = TextMuted.copy(alpha = 0.65f),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Phone,
                        imeAction = ImeAction.Send
                    ),
                    keyboardActions = KeyboardActions(onSend = { onCallAction("dial") }),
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
                        .testTag("dial_number_input")
                )

                MetallicButton(
                    text = stringResource(R.string.btn_dial),
                    icon = Icons.Rounded.Call,
                    onClick = { onCallAction("dial") },
                    style = MetallicButtonStyle.GOLD,
                    testTag = "dial_button",
                    modifier = Modifier.width(92.dp)
                )
            }
        }

        // 2. Laptop Notifications Mirror Card
        GunmetalCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CardHeaderLabel(
                    title = "${stringResource(R.string.notifications_card_title)} (${state.notifications.size})"
                )
                MetallicButton(
                    text = stringResource(R.string.btn_test_alert),
                    icon = Icons.Rounded.NotificationsActive,
                    onClick = onTestNotification,
                    compact = true,
                    testTag = "test_alert_button"
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (state.notifications.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ObsidianDeep)
                        .border(1.dp, SubtleBorder, RoundedCornerShape(12.dp))
                        .padding(18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.notifications_empty),
                        color = TextMuted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.notifications.forEach { notif ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(ObsidianDeep)
                                .border(1.dp, SubtleBorder, RoundedCornerShape(12.dp))
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .heightIn(min = 56.dp)
                                    .background(ChampagneGold)
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = notif.app,
                                        color = ChampagneGold,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = notif.time,
                                        color = TextMuted,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = notif.title,
                                    color = TextPrimary,
                                    style = MaterialTheme.typography.titleSmall
                                )
                                if (notif.body.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = notif.body,
                                        color = TextMuted,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
