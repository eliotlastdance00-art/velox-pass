package tm.veloxpass.feature.sniper

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.model.WagonLayoutDomain

private val WAGON_LAYOUT_CODES = listOf(
    "KP20", "KP38", "KP36", "KP18", "KP28",
    "PL54", "PL52", "SW18", "SW20", "UW72", "UW80",
)

@Composable
fun WagonSeatMapDialog(
    closeLabel: String,
    loadLayout: (String) -> WagonLayoutDomain?,
    onDismiss: () -> Unit,
) {
    var selectedCode by remember { mutableStateOf("KP38") }
    val layout = remember(selectedCode) { loadLayout(selectedCode) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CyberPalette.CardSurface,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.sniper_wagon_map_title),
                    color = CyberPalette.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(R.string.sniper_wagon_map_legend),
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(WAGON_LAYOUT_CODES) { code ->
                        FilterChip(
                            selected = code == selectedCode,
                            onClick = { selectedCode = code },
                            label = { Text(code, fontFamily = FontFamily.Monospace) },
                        )
                    }
                }
                if (layout == null || layout.seats.isEmpty()) {
                    Text(stringResource(R.string.sniper_wagon_map_unavailable), color = CyberPalette.Coral)
                } else {
                    WagonLayoutCanvas(layout = layout)
                    Text(
                        text = "${layout.code} · ${stringResource(R.string.sniper_wagon_seats_fmt, layout.seats.size)}",
                        color = CyberPalette.Cyan,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(closeLabel, color = CyberPalette.Cyan)
            }
        },
    )
}

@Composable
private fun WagonLayoutCanvas(layout: WagonLayoutDomain) {
    val wUnits = layout.width.coerceAtLeast(100.0)
    val hUnits = layout.height.coerceAtLeast(60.0)
    val aspect = (wUnits / hUnits).toFloat().coerceIn(1.5f, 4.5f)
    val canvasWidth = 520.dp
    val canvasHeight = (canvasWidth / aspect).coerceIn(130.dp, 210.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .clip(RoundedCornerShape(10.dp))
            .background(CyberPalette.Obsidian)
            .border(BorderStroke(1.dp, CyberPalette.Hairline), RoundedCornerShape(10.dp))
            .padding(8.dp),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .size(width = canvasWidth, height = canvasHeight),
        ) {
            val scaleX = maxWidth.value / wUnits.toFloat()
            val scaleY = maxHeight.value / hUnits.toFloat()

            layout.seats.forEach { seat ->
                val seatNum = seat.label.filter { it.isDigit() }.toIntOrNull() ?: 0
                val isLower = seatNum % 2 == 1
                val bg = if (isLower) CyberPalette.Cyan.copy(alpha = 0.22f) else CyberPalette.ElevatedSurface
                val border = if (isLower) CyberPalette.Cyan else CyberPalette.Hairline
                val xDp = (seat.x.toFloat() * scaleX).dp
                val yDp = (seat.y.toFloat() * scaleY).dp
                val wDp = (seat.w.toFloat() * scaleX).coerceAtLeast(18f).dp
                val hDp = (seat.h.toFloat() * scaleY).coerceAtLeast(16f).dp

                Box(
                    modifier = Modifier
                        .offset(x = xDp, y = yDp)
                        .size(width = wDp, height = hDp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(bg)
                        .border(1.dp, border, RoundedCornerShape(4.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = seat.label,
                        color = if (isLower) CyberPalette.Cyan else CyberPalette.TextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp,
                    )
                }
            }
        }
    }
}
