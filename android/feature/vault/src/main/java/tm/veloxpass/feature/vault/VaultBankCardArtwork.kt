package tm.veloxpass.feature.vault

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Contactless
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.model.VaultBankKind
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun VisualBankCardItem(
    card: SavedCardProfile,
    revealed: Boolean,
    cloak: Boolean,
    onToggleReveal: () -> Unit,
    onDelete: () -> Unit,
) {
    val accent = bankAccentColor(card.bank)
    val panText = when {
        cloak -> "•••• •••• •••• ••••"
        revealed -> card.pan.chunked(4).joinToString(" ")
        else -> {
            val tail = card.pan.filter(Char::isDigit).takeLast(4).padStart(4, '•')
            "•••• •••• •••• $tail"
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = CyberPalette.CardSurface,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            AuthenticBankCardFace(
                bank = card.bank,
                label = card.label,
                panDisplay = panText,
                expiryDisplay = if (revealed && !cloak) "${card.month}/${card.year} · CVC ${card.cvc}" else "${card.month}/${card.year}",
                holderDisplay = if (cloak) "••••••••••" else card.cardholder,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, top = 10.dp),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onToggleReveal,
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = if (revealed) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(if (revealed) R.string.btn_hide else R.string.btn_reveal),
                        color = accent,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = stringResource(R.string.btn_delete),
                        tint = CyberPalette.Coral,
                    )
                }
            }
        }
    }
}

@Composable
internal fun AuthenticBankCardFace(
    bank: VaultBankKind,
    label: String,
    panDisplay: String,
    expiryDisplay: String,
    holderDisplay: String,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val bgBrush = when (bank) {
        VaultBankKind.ALTYN_ASYR -> Brush.linearGradient(
            listOf(Color(0xFF064E3B), Color(0xFF0D7C5F), Color(0xFF0A3A35)),
        )
        VaultBankKind.SENAGAT_BANK -> Brush.linearGradient(
            listOf(Color(0xFF475569), Color(0xFF334155), Color(0xFF1E293B)),
        )
        VaultBankKind.VISA -> Brush.linearGradient(
            listOf(Color(0xFF0D2B6B), Color(0xFF15459B), Color(0xFF091B48)),
        )
    }

    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bgBrush),
    ) {
        // Authentic bank surface artwork
        BankArtworkOverlay(
            bank = bank,
            modifier = Modifier.matchParentSize(),
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (bank == VaultBankKind.SENAGAT_BANK) 24.dp else 14.dp,
                    end = 14.dp,
                    top = if (compact) 10.dp else 14.dp,
                    bottom = if (compact) 10.dp else 14.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (bank == VaultBankKind.SENAGAT_BANK) {
                        SenagatStarEmblem(modifier = Modifier.size(if (compact) 20.dp else 24.dp))
                    }
                    Text(
                        text = when {
                            label.isNotBlank() -> label
                            bank == VaultBankKind.SENAGAT_BANK -> "SENAGAT BANK"
                            bank == VaultBankKind.VISA -> "VISA"
                            else -> "ALTYN ASYR"
                        },
                        color = if (bank == VaultBankKind.SENAGAT_BANK) Color(0xFFFDE68A) else Color.White,
                        fontWeight = FontWeight.Bold,
                        style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                when (bank) {
                    VaultBankKind.VISA -> Text(
                        text = "VISA",
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = if (compact) 16.sp else 20.sp,
                        letterSpacing = 1.sp,
                    )
                    VaultBankKind.SENAGAT_BANK -> CyberStatusChip("SENAGAT BANK", Color(0xFFFBBF24))
                    VaultBankKind.ALTYN_ASYR -> CyberStatusChip("ALTYN ASYR", Color(0xFF34D399))
                }
            }

            if (!compact) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EmvGoldChip()
                    Icon(
                        imageVector = Icons.Outlined.Contactless,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.8f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Text(
                text = panDisplay,
                color = Color.White,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 14.sp else 17.sp,
                letterSpacing = 1.2.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "$expiryDisplay · ${holderDisplay.ifBlank { "CARDHOLDER" }}",
                    color = Color.White.copy(alpha = 0.85f),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                if (bank == VaultBankKind.SENAGAT_BANK) {
                    Text(
                        text = "ALTYN ASYR",
                        color = Color(0xFFFBBF24),
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmvGoldChip() {
    Canvas(modifier = Modifier.size(width = 34.dp, height = 24.dp)) {
        drawRoundRect(
            brush = Brush.linearGradient(listOf(Color(0xFFFCD34D), Color(0xFFD97706))),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
        )
        val stroke = Stroke(width = 1.dp.toPx())
        drawLine(
            color = Color(0xFF78350F).copy(alpha = 0.55f),
            start = Offset(0f, size.height * 0.5f),
            end = Offset(size.width, size.height * 0.5f),
            strokeWidth = 1.dp.toPx(),
        )
        drawLine(
            color = Color(0xFF78350F).copy(alpha = 0.55f),
            start = Offset(size.width * 0.35f, 0f),
            end = Offset(size.width * 0.35f, size.height),
            strokeWidth = 1.dp.toPx(),
        )
        drawLine(
            color = Color(0xFF78350F).copy(alpha = 0.55f),
            start = Offset(size.width * 0.65f, 0f),
            end = Offset(size.width * 0.65f, size.height),
            strokeWidth = 1.dp.toPx(),
        )
        drawRoundRect(
            color = Color(0xFF78350F).copy(alpha = 0.4f),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            style = stroke,
        )
    }
}

@Composable
private fun SenagatStarEmblem(modifier: Modifier = Modifier) {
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
        drawPath(path, color = Color(0xFFFBBF24), style = Stroke(width = 1.5.dp.toPx()))
        drawCircle(color = Color(0xFFFDE68A), radius = r * 0.32f, center = Offset(cx, cy))
    }
}

@Composable
private fun BankArtworkOverlay(bank: VaultBankKind, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        when (bank) {
            VaultBankKind.SENAGAT_BANK -> {
                // 5 velayat carpet göl diamonds along the left edge (matching authentic Senagat Bank card)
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
                    val cx = 11.dp.toPx()
                    val rx = 5.dp.toPx()
                    val ry = 6.dp.toPx()
                    val diamond = Path().apply {
                        moveTo(cx, cy - ry)
                        lineTo(cx + rx, cy)
                        lineTo(cx, cy + ry)
                        lineTo(cx - rx, cy)
                        close()
                    }
                    drawPath(diamond, color = col.copy(alpha = 0.85f))
                    drawPath(diamond, color = Color(0xFFFDE68A).copy(alpha = 0.7f), style = Stroke(width = 0.9.dp.toPx()))
                }
                drawCircle(
                    color = Color.White.copy(alpha = 0.06f),
                    radius = size.height * 0.65f,
                    center = Offset(size.width * 0.85f, size.height * 0.35f),
                )
            }
            VaultBankKind.ALTYN_ASYR -> {
                // Subtle golden-emerald carpet ornament border along top & left
                val step = 18.dp.toPx()
                var x = 14.dp.toPx()
                while (x < size.width - 14.dp.toPx()) {
                    drawCircle(
                        color = Color(0xFFFCD34D).copy(alpha = 0.16f),
                        radius = 3.dp.toPx(),
                        center = Offset(x, 8.dp.toPx()),
                    )
                    x += step
                }
                drawCircle(
                    color = Color(0xFF34D399).copy(alpha = 0.12f),
                    radius = size.height * 0.7f,
                    center = Offset(size.width * 0.9f, size.height * 0.85f),
                )
            }
            VaultBankKind.VISA -> {
                // Geometric VISA diagonal ribbons
                drawRect(
                    color = Color(0xFF3B82F6).copy(alpha = 0.16f),
                    topLeft = Offset(size.width * 0.55f, -size.height * 0.2f),
                    size = Size(size.width * 0.55f, size.height * 1.4f),
                )
                drawCircle(
                    color = Color(0xFFFBBF24).copy(alpha = 0.12f),
                    radius = size.height * 0.45f,
                    center = Offset(size.width * 0.92f, size.height * 0.85f),
                )
            }
        }
    }
}

internal fun bankAccentColor(bank: VaultBankKind): Color = when (bank) {
    VaultBankKind.ALTYN_ASYR -> Color(0xFF10B981)
    VaultBankKind.SENAGAT_BANK -> Color(0xFFF59E0B)
    VaultBankKind.VISA -> Color(0xFF60A5FA)
}
