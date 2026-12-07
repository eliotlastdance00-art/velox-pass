package tm.veloxpass.core.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlin.random.Random

data class HudTelemetry(
    val activeTasks: Int = 0,
    val lockedTasks: Int = 0,
    val rateCooldownSec: Int = 0,
    val serverNowMs: Long = System.currentTimeMillis(),
    val latencyMs: Long? = null,
)

data class HudLabels(
    val statusGhost: String = "GHOST CLOAK",
    val statusGatePrefix: String = "429 GATE",
    val statusArmedSuffix: String = "ARMED",
    val statusIdle: String = "HUD STANDBY",
    val statusIdleTile: String = "IDLE",
    val metricTasks: String = "TASKS",
    val metricGate: String = "RATE GATE",
    val metricMidnight: String = "00:00 TMT",
    val gateClear: String = "CLEAR",
    val panicStop: String = "PANIC STOP",
    val ghostCloak: String = "GHOST",
    val ghostUnmask: String = "UNMASK",
    val testSiren: String = "TEST SIREN",
)

private val ASHGABAT_ZONE: ZoneId = ZoneId.of("Asia/Ashgabat")
private const val TARGET_BRAND = "VELOX PASS"
private const val SCRAMBLE_CHARS = "VELOXPASS01#"

@Composable
fun VeloxMaskBrandTitle(
    telemetry: HudTelemetry,
    ghostCloak: Boolean,
    hudOpen: Boolean,
    labels: HudLabels,
    onToggleHud: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    var triggerCount by remember { mutableIntStateOf(0) }
    var displayTitle by remember { mutableStateOf(TARGET_BRAND) }

    val glitchOffsetX = remember { Animatable(0f) }
    val glitchScale = remember { Animatable(1f) }

    val infinite = rememberInfiniteTransition(label = "vpass_idle")
    val scanProgress by infinite.animateFloat(
        initialValue = -0.3f,
        targetValue = 1.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "scanline",
    )
    val pulseAlpha by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 0.3f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dot_pulse",
    )

    LaunchedEffect(triggerCount) {
        if (triggerCount == 0) return@LaunchedEffect
        val offsets = listOf(-6f, 6f, -4f, 3f, 0f)
        val scales = listOf(1.08f, 0.94f, 1.05f, 0.98f, 1f)
        for (step in offsets.indices) {
            glitchOffsetX.snapTo(offsets[step])
            glitchScale.snapTo(scales[step])
            val resolved = ((step + 1) * TARGET_BRAND.length) / offsets.size
            displayTitle = TARGET_BRAND.mapIndexed { idx, ch ->
                if (ch == '-' || idx < resolved) ch
                else SCRAMBLE_CHARS[Random.nextInt(SCRAMBLE_CHARS.length)]
            }.joinToString("")
            delay(52L)
        }
        glitchOffsetX.snapTo(0f)
        glitchScale.snapTo(1f)
        displayTitle = TARGET_BRAND
    }

    val statusDotColor = when {
        ghostCloak -> CyberPalette.Cyan
        telemetry.rateCooldownSec > 0 -> CyberPalette.Amber
        telemetry.activeTasks > 0 -> CyberPalette.Emerald
        else -> CyberPalette.Cyan
    }
    val statusText = when {
        ghostCloak -> labels.statusGhost
        telemetry.rateCooldownSec > 0 -> "${labels.statusGatePrefix} ${telemetry.rateCooldownSec}s"
        telemetry.activeTasks > 0 -> "${telemetry.activeTasks} ${labels.statusArmedSuffix}"
        else -> labels.statusIdle
    }
    val badgeBorder = if (ghostCloak || hudOpen) CyberPalette.BorderStrong else CyberPalette.Hairline
    val shouldPulse = telemetry.activeTasks > 0 || telemetry.rateCooldownSec > 0 || ghostCloak

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                triggerCount++
                onToggleHud()
            }
            .padding(end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        VeloxMaskBadge(
            glitchOffsetX = glitchOffsetX.value,
            glitchScale = glitchScale.value,
            badgeBorder = badgeBorder,
            scanProgress = scanProgress,
        )
        VeloxMaskStatusColumn(
            displayTitle = displayTitle,
            statusText = statusText,
            statusDotColor = statusDotColor,
            dotAlpha = if (shouldPulse) pulseAlpha else 0.75f,
        )
    }
}

@Composable
private fun VeloxMaskBadge(
    glitchOffsetX: Float,
    glitchScale: Float,
    badgeBorder: Color,
    scanProgress: Float,
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .offset { IntOffset(glitchOffsetX.roundToInt(), 0) }
            .graphicsLayer(scaleX = glitchScale, scaleY = glitchScale)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF0A0D12))
            .border(0.85.dp, badgeBorder, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_vpass_mask),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(scaleX = 1.24f, scaleY = 1.24f),
        )
        if (scanProgress in 0f..1f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.2.dp)
                    .align(Alignment.TopCenter)
                    .offset { IntOffset(0, (scanProgress * 34.dp.toPx()).roundToInt()) }
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                CyberPalette.Cyan.copy(alpha = 0.5f),
                                Color.Transparent,
                            ),
                        ),
                    ),
            )
        }
    }
}

@Composable
private fun VeloxMaskStatusColumn(
    displayTitle: String,
    statusText: String,
    statusDotColor: Color,
    dotAlpha: Float,
) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = displayTitle,
            color = CyberPalette.TextPrimary,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            letterSpacing = 0.8.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .alpha(dotAlpha)
                    .clip(CircleShape)
                    .background(statusDotColor),
            )
            Text(
                text = statusText,
                color = CyberPalette.TextSecondary,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                fontSize = 9.5.sp,
                letterSpacing = 0.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun StealthCommandHudDrawer(
    visible: Boolean,
    telemetry: HudTelemetry,
    ghostCloak: Boolean,
    panicBusy: Boolean,
    labels: HudLabels,
    onPanicStop: () -> Unit,
    onToggleGhost: () -> Unit,
    onTestSiren: () -> Unit,
) {
    var tickNowMs by remember { mutableLongStateOf(telemetry.serverNowMs) }

    LaunchedEffect(visible, telemetry.serverNowMs) {
        tickNowMs = telemetry.serverNowMs
        while (visible) {
            delay(1000L)
            tickNowMs += 1000L
        }
    }

    val midnightCountdown = remember(tickNowMs) { formatMidnightCountdown(tickNowMs) }

    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(animationSpec = tween(200)) + fadeIn(animationSpec = tween(160)),
        exit = shrinkVertically(animationSpec = tween(160)) + fadeOut(animationSpec = tween(130)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(CyberPalette.TerminalWell)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HudMetricsRow(
                telemetry = telemetry,
                labels = labels,
                midnightCountdown = midnightCountdown,
            )
            HudActionsRow(
                telemetry = telemetry,
                ghostCloak = ghostCloak,
                panicBusy = panicBusy,
                labels = labels,
                onPanicStop = onPanicStop,
                onToggleGhost = onToggleGhost,
                onTestSiren = onTestSiren,
            )
            HorizontalDivider(thickness = 1.dp, color = CyberPalette.Hairline)
        }
    }
}

@Composable
private fun HudMetricsRow(
    telemetry: HudTelemetry,
    labels: HudLabels,
    midnightCountdown: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HudMetricTile(
            modifier = Modifier.weight(1f),
            label = labels.metricTasks,
            value = if (telemetry.activeTasks > 0) {
                "${telemetry.activeTasks} ${labels.statusArmedSuffix}"
            } else {
                labels.statusIdleTile
            },
            valueColor = if (telemetry.activeTasks > 0) CyberPalette.Emerald else CyberPalette.TextSecondary,
        )
        HudMetricTile(
            modifier = Modifier.weight(1f),
            label = labels.metricGate,
            value = if (telemetry.rateCooldownSec > 0) "${telemetry.rateCooldownSec}s" else labels.gateClear,
            valueColor = if (telemetry.rateCooldownSec > 0) CyberPalette.Amber else CyberPalette.Cyan,
        )
        HudMetricTile(
            modifier = Modifier.weight(1f),
            label = labels.metricMidnight,
            value = midnightCountdown,
            valueColor = CyberPalette.Amber,
        )
    }
}

@Composable
private fun HudActionsRow(
    telemetry: HudTelemetry,
    ghostCloak: Boolean,
    panicBusy: Boolean,
    labels: HudLabels,
    onPanicStop: () -> Unit,
    onToggleGhost: () -> Unit,
    onTestSiren: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HudActionChip(
            modifier = Modifier.weight(1f),
            label = labels.panicStop,
            icon = CyberIcons.Stop,
            accent = CyberPalette.Coral,
            active = telemetry.activeTasks > 0,
            enabled = !panicBusy,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onPanicStop()
            },
        )
        HudActionChip(
            modifier = Modifier.weight(1f),
            label = if (ghostCloak) labels.ghostUnmask else labels.ghostCloak,
            icon = CyberIcons.VaultMask,
            accent = CyberPalette.Cyan,
            active = ghostCloak,
            enabled = true,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onToggleGhost()
            },
        )
        HudActionChip(
            modifier = Modifier.weight(1f),
            label = labels.testSiren,
            icon = CyberIcons.PulseWave,
            accent = CyberPalette.Emerald,
            active = false,
            enabled = true,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onTestSiren()
            },
        )
    }
}

