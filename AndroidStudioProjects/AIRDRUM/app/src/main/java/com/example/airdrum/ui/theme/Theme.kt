package com.example.airdrum.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val AirDrumColors = darkColorScheme(
    primary = Lime,
    onPrimary = Color010,
    primaryContainer = LimeDeep,
    onPrimaryContainer = LimeSoft,
    secondary = CymbalCyan,
    onSecondary = Color021,
    secondaryContainer = CyanDeep,
    onSecondaryContainer = ColorBDE,
    tertiary = Amber,
    onTertiary = Color021,
    tertiaryContainer = AmberDeep,
    onTertiaryContainer = ColorFFE2,
    background = InkBg,
    onBackground = InkText,
    surface = InkSurface,
    onSurface = InkText,
    surfaceVariant = InkSurfaceHi,
    onSurfaceVariant = InkMuted,
    surfaceContainer = InkSurface,
    surfaceContainerHigh = InkSurfaceHi,
    surfaceContainerHighest = InkSurfaceHi,
    outline = InkOutline,
    outlineVariant = InkOutline,
    error = InkError,
    onError = Color021
)

private val AirDrumShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun AIRDRUMTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = AirDrumColors,
        typography = Typography,
        shapes = AirDrumShapes,
        content = content
    )
}
