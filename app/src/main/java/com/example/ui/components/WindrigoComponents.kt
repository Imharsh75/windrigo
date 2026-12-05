package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CallAnswerBorder
import com.example.ui.theme.CallAnswerBottom
import com.example.ui.theme.CallAnswerText
import com.example.ui.theme.CallAnswerTop
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChampagneGoldBorder
import com.example.ui.theme.ChampagneGoldTint
import com.example.ui.theme.DangerBorder
import com.example.ui.theme.DangerBottom
import com.example.ui.theme.DangerText
import com.example.ui.theme.DangerTop
import com.example.ui.theme.GunmetalBottom
import com.example.ui.theme.GunmetalButtonBottom
import com.example.ui.theme.GunmetalButtonTop
import com.example.ui.theme.GunmetalTop
import com.example.ui.theme.MetallicBorder
import com.example.ui.theme.ObsidianDeep
import com.example.ui.theme.StatusLiveGreen
import com.example.ui.theme.SubtleBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary

enum class MetallicButtonStyle {
    DEFAULT,
    GOLD,
    ANSWER,
    DANGER
}

@Composable
fun WindrigoLogo(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sx = w / 64f
        val sy = h / 64f

        // Outer metallic frame
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF2B2F3A), Color(0xFF15181F)),
                start = Offset(0f, 0f),
                end = Offset(w, h)
            ),
            topLeft = Offset(2f * sx, 2f * sy),
            size = Size(60f * sx, 60f * sy),
            cornerRadius = CornerRadius(14f * sx, 14f * sy)
        )
        drawRoundRect(
            color = Color(0x8CE5D0B1),
            topLeft = Offset(2f * sx, 2f * sy),
            size = Size(60f * sx, 60f * sy),
            cornerRadius = CornerRadius(14f * sx, 14f * sy),
            style = Stroke(width = 1.6f * sx)
        )

        val goldBrush = Brush.linearGradient(
            colors = listOf(Color(0xFFF3E5CF), ChampagneGold, Color(0xFFCBB18B)),
            start = Offset(10f * sx, 14f * sy),
            end = Offset(54f * sx, 50f * sy)
        )

        // Upper wind crest line
        val topWind = Path().apply {
            moveTo(12f * sx, 24f * sy)
            lineTo(39f * sx, 24f * sy)
            cubicTo(45f * sx, 24f * sy, 48f * sx, 20f * sy, 48f * sx, 16f * sy)
            cubicTo(48f * sx, 12.5f * sy, 44.5f * sx, 11f * sy, 41.5f * sx, 12.8f * sy)
        }
        drawPath(
            path = topWind,
            brush = goldBrush,
            style = Stroke(width = 3.2f * sx, cap = StrokeCap.Round)
        )

        // Center crisp white speed vector
        val midWind = Path().apply {
            moveTo(10f * sx, 33f * sy)
            lineTo(48f * sx, 33f * sy)
            cubicTo(53f * sx, 33f * sy, 55f * sx, 37f * sy, 52.5f * sx, 40.5f * sy)
            cubicTo(50.5f * sx, 43f * sy, 46.5f * sx, 42.5f * sy, 45.2f * sx, 40f * sy)
        }
        drawPath(
            path = midWind,
            color = Color.White,
            style = Stroke(width = 3.4f * sx, cap = StrokeCap.Round)
        )

        // Lower wind crest line
        val bottomWind = Path().apply {
            moveTo(16f * sx, 42f * sy)
            lineTo(36f * sx, 42f * sy)
            cubicTo(41f * sx, 42f * sy, 43f * sx, 46f * sy, 40.5f * sx, 49.5f * sy)
            cubicTo(38.5f * sx, 52f * sy, 34.5f * sx, 51.5f * sy, 33.5f * sx, 49f * sy)
        }
        drawPath(
            path = bottomWind,
            brush = goldBrush,
            style = Stroke(width = 3.0f * sx, cap = StrokeCap.Round)
        )
    }
}

@Composable
fun GunmetalCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(14.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(GunmetalTop, GunmetalBottom)
                )
            )
            .border(BorderStroke(1.dp, MetallicBorder), shape)
            .padding(contentPadding),
        content = content
    )
}

@Composable
fun MetallicButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: MetallicButtonStyle = MetallicButtonStyle.DEFAULT,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    compact: Boolean = false,
    testTag: String? = null
) {
    val shape = RoundedCornerShape(if (compact) 20.dp else 11.dp)
    val bgBrush = when (style) {
        MetallicButtonStyle.DEFAULT -> Brush.verticalGradient(
            listOf(GunmetalButtonTop, GunmetalButtonBottom)
        )
        MetallicButtonStyle.GOLD -> Brush.verticalGradient(
            listOf(Color(0x40E5D0B1), ChampagneGoldTint)
        )
        MetallicButtonStyle.ANSWER -> Brush.verticalGradient(
            listOf(CallAnswerTop, CallAnswerBottom)
        )
        MetallicButtonStyle.DANGER -> Brush.verticalGradient(
            listOf(DangerTop, DangerBottom)
        )
    }
    val borderColor = when (style) {
        MetallicButtonStyle.DEFAULT -> SubtleBorder
        MetallicButtonStyle.GOLD -> ChampagneGoldBorder
        MetallicButtonStyle.ANSWER -> CallAnswerBorder
        MetallicButtonStyle.DANGER -> DangerBorder
    }
    val textColor = when (style) {
        MetallicButtonStyle.DEFAULT -> TextPrimary
        MetallicButtonStyle.GOLD -> ChampagneGold
        MetallicButtonStyle.ANSWER -> CallAnswerText
        MetallicButtonStyle.DANGER -> DangerText
    }

    val interactionSource = remember { MutableInteractionSource() }
    val baseModifier = modifier
        .let { if (testTag != null) it.testTag(testTag) else it }
        .defaultMinSize(minWidth = 48.dp, minHeight = if (compact) 40.dp else 48.dp)
        .clip(shape)
        .background(bgBrush)
        .border(BorderStroke(1.dp, borderColor), shape)
        .clickable(
            enabled = enabled,
            role = Role.Button,
            interactionSource = interactionSource,
            indication = ripple(color = ChampagneGold.copy(alpha = 0.25f)),
            onClick = onClick
        )
        .padding(
            horizontal = if (compact) 12.dp else 10.dp,
            vertical = if (compact) 8.dp else 10.dp
        )

    Row(
        modifier = baseModifier,
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(if (compact) 15.dp else 16.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
        }
        Text(
            text = text,
            color = if (enabled) textColor else TextMuted,
            style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
            fontSize = if (compact) 11.5.sp else 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun CardHeaderLabel(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        color = TextMuted,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp,
        modifier = modifier
    )
}

@Composable
fun BatteryMiniShell(
    level: Int?,
    plugged: Boolean,
    modifier: Modifier = Modifier
) {
    val pct = (level ?: 0).coerceIn(0, 100) / 100f
    val fillColor = when {
        plugged -> StatusLiveGreen
        level != null && level <= 20 -> DangerText
        else -> ChampagneGold
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(
            modifier = Modifier
                .width(22.dp)
                .height(11.dp)
                .border(1.dp, Color(0x66E5D0B1), RoundedCornerShape(3.dp))
                .padding(2.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(pct)
                    .height(7.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(fillColor)
            )
        }
        Box(
            modifier = Modifier
                .width(2.dp)
                .height(5.dp)
                .clip(RoundedCornerShape(topEnd = 1.dp, bottomEnd = 1.dp))
                .background(Color(0x66E5D0B1))
        )
    }
}

@Composable
fun GoldSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier
) {
    Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = valueRange,
        modifier = modifier,
        colors = SliderDefaults.colors(
            thumbColor = ChampagneGold,
            activeTrackColor = ChampagneGold,
            inactiveTrackColor = ObsidianDeep,
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.Transparent
        )
    )
}
