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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object CyberPalette {
    // 3-tier matte Obsidian elevation (never pure #000000, zero childish neon)
    val Obsidian = Color(0xFF07090D)
    val TerminalWell = Color(0xFF0A0D13)
    val CardSurface = Color(0xFF0E1218)
    val ElevatedSurface = Color(0xFF141922)
    val SurfaceHover = Color(0xFF1A202B)
    val Hairline = Color(0xFF1D2430)
    val BorderStrong = Color(0xFF2B3444)

    // Restrained tactical signal accents (10% rule)
    val Cyan = Color(0xFF3A9EB5)
    val CyanMuted = Color(0xFF15343E)
    val SkyAccent = Color(0xFF4B89AC)
    val Emerald = Color(0xFF2FA36B)
    val Amber = Color(0xFFC98C2B)
    val Coral = Color(0xFFC94F4F)
    val Indigo = Color(0xFF6366F1)

    // Dark-mode calibrated text hierarchy (Rule of 2% off-white, zero halation)
    val TextPrimary = Color(0xFFE6EAF2)
    val TextSecondary = Color(0xFF8A94A6)
    val TextMuted = Color(0xFF5A6373)

    val MonoInput = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.6.sp,
        fontFeatureSettings = "tnum",
    )

    val MonoTelemetry = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp,
        fontFeatureSettings = "tnum",
    )
}

val LocalGhostCloak = compositionLocalOf { false }

private val CyberDarkColors = darkColorScheme(
    primary = CyberPalette.Cyan,
    onPrimary = Color(0xFF061116),
    primaryContainer = CyberPalette.CyanMuted,
    onPrimaryContainer = CyberPalette.TextPrimary,
    secondary = CyberPalette.Emerald,
    onSecondary = Color(0xFF05170F),
    secondaryContainer = Color(0xFF11291E),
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
        letterSpacing = (-0.15).sp,
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.sp,
    ),
    titleSmall = TextStyle(
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.15.sp,
    ),
    bodyMedium = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.15.sp,
    ),
    bodySmall = TextStyle(
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.2.sp,
    ),
    labelLarge = TextStyle(
        fontSize = 13.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.2.sp,
    ),
    labelMedium = TextStyle(
        fontSize = 11.5.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.25.sp,
    ),
    labelSmall = TextStyle(
        fontSize = 10.5.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.35.sp,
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
