package com.relaysms.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ObsidianBg = Color(0xFF0B0E14)
val SurfaceCard = Color(0xFF121721)
val SurfaceElevated = Color(0xFF181F2C)
val HairlineBorder = Color(0xFF232C3D)
val TealAccent = Color(0xFF2DD4BF)
val TealSolid = Color(0xFF14B8A6)
val TextPrimary = Color(0xFFE6ECF5)
val TextSecondary = Color(0xFF9AA7BD)
val StatusSuccess = Color(0xFF34D399)
val StatusWarning = Color(0xFFFBBF24)
val StatusError = Color(0xFFF87171)

private val RelayDarkColorScheme = darkColorScheme(
    primary = TealAccent,
    onPrimary = Color(0xFF06231F),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF06202C),
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = SurfaceCard,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = HairlineBorder,
    error = StatusError,
    onError = Color(0xFF2B0A0A)
)

@Composable
fun RelaySmsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = RelayDarkColorScheme,
        content = content
    )
}
