package tm.veloxpass.core.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object CyberPalette {
    val Obsidian = Color(0xFF080B10)
    val CardSurface = Color(0xFF10161F)
    val ElevatedSurface = Color(0xFF151D28)
    val Hairline = Color(0xFF1C2533)
    val Cyan = Color(0xFF22D3EE)
    val CyanMuted = Color(0xFF0E7490)
    val SkyAccent = Color(0xFF38BDF8)
    val Emerald = Color(0xFF10B981)
    val Amber = Color(0xFFF59E0B)
    val Coral = Color(0xFFEF4444)
    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
}

val LocalGhostCloak = compositionLocalOf { false }

private val CyberDarkColors = darkColorScheme(
    primary = CyberPalette.Cyan,
    onPrimary = Color(0xFF041318),
    primaryContainer = Color(0xFF0B2933),
    onPrimaryContainer = CyberPalette.Cyan,
    secondary = CyberPalette.Emerald,
    onSecondary = Color(0xFF031A12),
    secondaryContainer = Color(0xFF092A20),
    onSecondaryContainer = CyberPalette.Emerald,
    tertiary = CyberPalette.Amber,
    onTertiary = Color(0xFF1F1400),
    background = CyberPalette.Obsidian,
    onBackground = CyberPalette.TextPrimary,
    surface = CyberPalette.CardSurface,
    onSurface = CyberPalette.TextPrimary,
    surfaceVariant = CyberPalette.ElevatedSurface,
    onSurfaceVariant = CyberPalette.TextSecondary,
    outline = CyberPalette.Hairline,
    outlineVariant = Color(0xFF161E2B),
    error = CyberPalette.Coral,
    onError = Color.White,
)

private val CyberShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(16.dp),
)

@Composable
fun VeloxPassTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CyberDarkColors,
        shapes = CyberShapes,
        content = content,
    )
}
