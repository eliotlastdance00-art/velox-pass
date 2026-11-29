package tm.veloxpass.core.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object CyberPalette {
    val Obsidian = Color(0xFF090B0E)
    val CardSurface = Color(0xFF101319)
    val ElevatedSurface = Color(0xFF161A22)
    val SurfaceHover = Color(0xFF1C212B)
    val Hairline = Color(0xFF202632)
    val BorderStrong = Color(0xFF2B3342)

    // Restrained, closed tactical accents (non-neon, high legibility on deep obsidian)
    val Cyan = Color(0xFF3A9EB5)
    val CyanMuted = Color(0xFF1A434F)
    val SkyAccent = Color(0xFF4B89AC)
    val Emerald = Color(0xFF2FA36B)
    val Amber = Color(0xFFC98C2B)
    val Coral = Color(0xFFC94F4F)

    val TextPrimary = Color(0xFFEAEEF5)
    val TextSecondary = Color(0xFF8A94A6)
    val TextMuted = Color(0xFF5D6677)
}

val LocalGhostCloak = compositionLocalOf { false }

private val CyberDarkColors = darkColorScheme(
    primary = CyberPalette.Cyan,
    onPrimary = Color(0xFF061116),
    primaryContainer = CyberPalette.CyanMuted,
    onPrimaryContainer = CyberPalette.TextPrimary,
    secondary = CyberPalette.Emerald,
    onSecondary = Color(0xFF05170F),
    secondaryContainer = Color(0xFF122B20),
    onSecondaryContainer = CyberPalette.Emerald,
    tertiary = CyberPalette.Amber,
    onTertiary = Color(0xFF1A1104),
    background = CyberPalette.Obsidian,
    onBackground = CyberPalette.TextPrimary,
    surface = CyberPalette.CardSurface,
    onSurface = CyberPalette.TextPrimary,
    surfaceVariant = CyberPalette.ElevatedSurface,
    onSurfaceVariant = CyberPalette.TextSecondary,
    outline = CyberPalette.BorderStrong,
    outlineVariant = CyberPalette.Hairline,
    error = CyberPalette.Coral,
    onError = Color(0xFF1A0707),
)

private val CyberTypography = Typography(
    titleLarge = TextStyle(
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.1).sp,
    ),
    titleSmall = TextStyle(
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodyMedium = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontSize = 13.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Medium,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.2.sp,
    ),
)

private val CyberShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(14.dp),
)

@Composable
fun VeloxPassTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CyberDarkColors,
        typography = CyberTypography,
        shapes = CyberShapes,
        content = content,
    )
}
