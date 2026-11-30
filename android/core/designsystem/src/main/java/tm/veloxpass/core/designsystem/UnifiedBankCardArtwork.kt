package tm.veloxpass.core.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.model.VaultBankKind
import kotlin.math.cos
import kotlin.math.sin

fun bankCardAccentColor(bank: VaultBankKind): Color = when (bank) {
    VaultBankKind.ALTYN_ASYR -> CyberPalette.Emerald
    VaultBankKind.SENAGAT_BANK -> CyberPalette.Amber
    VaultBankKind.OTHER -> Color(0xFFA78BFA)
    VaultBankKind.VISA -> CyberPalette.Cyan
}

internal fun bankCardBrush(bank: VaultBankKind): Brush = when (bank) {
    VaultBankKind.ALTYN_ASYR -> Brush.linearGradient(
        listOf(Color(0xFF0C382D), Color(0xFF08271F), Color(0xFF061B16)),
    )
    VaultBankKind.SENAGAT_BANK -> Brush.linearGradient(
        listOf(Color(0xFF232C3B), Color(0xFF1A212D), Color(0xFF121721)),
    )
    VaultBankKind.OTHER -> Brush.linearGradient(
        listOf(Color(0xFF20223D), Color(0xFF17192E), Color(0xFF101222)),
    )
    VaultBankKind.VISA -> Brush.linearGradient(
        listOf(Color(0xFF0E2554), Color(0xFF0B1C40), Color(0xFF07122B)),
    )
}

@Composable
internal fun EmvMetallicChip(platinum: Boolean = false) {
    val startCol = if (platinum) Color(0xFFE2E8F0) else Color(0xFFF3D078)
    val endCol = if (platinum) Color(0xFF94A3B8) else Color(0xFFC28E28)
    val lineCol = if (platinum) Color(0xFF334155) else Color(0xFF6B4709)

    Canvas(modifier = Modifier.size(width = 34.dp, height = 24.dp)) {
        drawRoundRect(
            brush = Brush.linearGradient(listOf(startCol, endCol)),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
        )
        val strokePx = 0.85.dp.toPx()
        drawLine(
            color = lineCol.copy(alpha = 0.55f),
            start = Offset(0f, size.height * 0.5f),
            end = Offset(size.width, size.height * 0.5f),
            strokeWidth = strokePx,
        )
        drawLine(
            color = lineCol.copy(alpha = 0.55f),
            start = Offset(size.width * 0.34f, 0f),
            end = Offset(size.width * 0.34f, size.height),
            strokeWidth = strokePx,
        )
        drawLine(
            color = lineCol.copy(alpha = 0.55f),
            start = Offset(size.width * 0.66f, 0f),
            end = Offset(size.width * 0.66f, size.height),
            strokeWidth = strokePx,
        )
        drawRoundRect(
            color = lineCol.copy(alpha = 0.42f),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            style = Stroke(width = strokePx),
        )
    }
}

@Composable
internal fun SenagatStarEmblem(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.minDimension * 0.45f
        val path = Path()
        for (i in 0 until 8) {
            val angle = Math.toRadians((i * 45.0) - 90.0)
            val rad = if (i % 2 == 0) r else r * 0.72f
            val x = cx + (rad * cos(angle)).toFloat()
            val y = cy + (rad * sin(angle)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, color = Color(0xFF15803D))
        drawPath(path, color = Color(0xFFFBBF24), style = Stroke(width = 1.25.dp.toPx()))
        drawCircle(color = Color(0xFFFDE68A), radius = r * 0.3f, center = Offset(cx, cy))
    }
}

@Composable
internal fun BankSurfaceArtworkOverlay(
    bank: VaultBankKind,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        drawLine(
            brush = Brush.linearGradient(
                listOf(Color.White.copy(alpha = 0.08f), Color.Transparent),
            ),
            start = Offset(0f, 0f),
            end = Offset(size.width * 0.75f, 0f),
            strokeWidth = 1.dp.toPx(),
        )
        when (bank) {
            VaultBankKind.SENAGAT_BANK -> drawSenagatGolColumn()
            VaultBankKind.ALTYN_ASYR -> drawAltynAsyrOrnament()
            VaultBankKind.OTHER -> drawOtherBankArcs()
            VaultBankKind.VISA -> drawRect(
                color = Color(0xFF3B82F6).copy(alpha = 0.12f),
                topLeft = Offset(size.width * 0.58f, -size.height * 0.2f),
                size = Size(size.width * 0.52f, size.height * 1.4f),
            )
        }
    }
}

private fun DrawScope.drawSenagatGolColumn() {
    val golColors = listOf(
        Color(0xFFDC2626),
        Color(0xFFEAB308),
        Color(0xFF16A34A),
        Color(0xFF2563EB),
        Color(0xFFD97706),
    )
    val stepY = size.height / 6f
    golColors.forEachIndexed { idx, col ->
        val cy = stepY * (idx + 1)
        val cx = 10.dp.toPx()
        val rx = 4.2.dp.toPx()
        val ry = 5.2.dp.toPx()
        val diamond = Path().apply {
            moveTo(cx, cy - ry)
            lineTo(cx + rx, cy)
            lineTo(cx, cy + ry)
            lineTo(cx - rx, cy)
            close()
        }
        drawPath(diamond, color = col.copy(alpha = 0.78f))
        drawPath(
            diamond,
            color = Color(0xFFFDE68A).copy(alpha = 0.55f),
            style = Stroke(width = 0.75.dp.toPx()),
        )
    }
}

private fun DrawScope.drawAltynAsyrOrnament() {
    val step = 18.dp.toPx()
    var x = 14.dp.toPx()
    while (x < size.width - 14.dp.toPx()) {
        drawCircle(
            color = Color(0xFFFCD34D).copy(alpha = 0.14f),
            radius = 2.dp.toPx(),
            center = Offset(x, 7.dp.toPx()),
        )
        x += step
    }
    drawCircle(
        color = Color(0xFF34D399).copy(alpha = 0.09f),
        radius = size.height * 0.65f,
        center = Offset(size.width * 0.92f, size.height * 0.9f),
    )
}

private fun DrawScope.drawOtherBankArcs() {
    listOf(0.45f, 0.72f).forEach { factor ->
        drawCircle(
            color = Color(0xFFA78BFA).copy(alpha = 0.08f),
            radius = size.height * factor,
            center = Offset(size.width * 0.92f, size.height * 0.18f),
            style = Stroke(width = 1.dp.toPx()),
        )
    }
}
