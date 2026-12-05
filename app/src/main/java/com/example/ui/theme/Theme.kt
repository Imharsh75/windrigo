package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val WindrigoDarkColorScheme = darkColorScheme(
    primary = ChampagneGold,
    onPrimary = OnChampagneGold,
    primaryContainer = ChampagneGoldTint,
    onPrimaryContainer = ChampagneGold,
    secondary = TextSubtle,
    onSecondary = ObsidianBottom,
    secondaryContainer = GunmetalTop,
    onSecondaryContainer = TextPrimary,
    tertiary = StatusLiveGreen,
    onTertiary = ObsidianBottom,
    background = ObsidianBottom,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = GunmetalBottom,
    onSurfaceVariant = TextMuted,
    outline = MetallicBorder,
    outlineVariant = SubtleBorder,
    error = DangerText,
    onError = DangerBottom,
    errorContainer = DangerTop,
    onErrorContainer = DangerText
)

val WindrigoShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun WindrigoTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = WindrigoDarkColorScheme,
        typography = WindrigoTypography,
        shapes = WindrigoShapes,
        content = content
    )
}
