package com.resqnet.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val SecondarySurface = androidx.compose.ui.graphics.Color(0xFFE6F4EA)

private val ResqColorScheme = lightColorScheme(
    primary = InfoBlue,
    onPrimary = OnAccent,
    primaryContainer = androidx.compose.ui.graphics.Color(0xFFDCE9F8),
    onPrimaryContainer = TextPrimary,
    secondary = SafeGreen,
    onSecondary = OnAccent,
    secondaryContainer = SecondarySurface,
    onSecondaryContainer = TextPrimary,
    tertiary = TransportWifi,
    onTertiary = OnAccent,
    background = AppBackground,
    onBackground = TextPrimary,
    surface = AppBackground,
    onSurface = TextPrimary,
    surfaceVariant = CardSurface,
    onSurfaceVariant = TextSecondary,
    outline = CardOutline,
    outlineVariant = SurfaceAlt,
    error = EmergencyRed,
    onError = OnAccent
)

private val ResqShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun ResqNetTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ResqColorScheme,
        typography = ResqTypography,
        shapes = ResqShapes,
        content = content
    )
}
