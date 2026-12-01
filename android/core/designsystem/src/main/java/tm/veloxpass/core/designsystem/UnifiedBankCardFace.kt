package tm.veloxpass.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Contactless
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tm.veloxpass.core.model.VaultBankKind

private const val ISO_7810_ID1_RATIO = 1.586f

@Composable
private fun defaultBankTitle(bank: VaultBankKind): String = when (bank) {
    VaultBankKind.ALTYN_ASYR -> "ALTYN ASYR"
    VaultBankKind.SENAGAT_BANK -> "SENAGAT BANK"
    VaultBankKind.OTHER -> stringResource(R.string.vault_bank_other).uppercase()
    VaultBankKind.VISA -> "VISA"
}

private fun badgeBankTitle(bank: VaultBankKind): String = when (bank) {
    VaultBankKind.ALTYN_ASYR -> "ALTYN ASYR"
    VaultBankKind.SENAGAT_BANK -> "SENAGAT"
    VaultBankKind.OTHER -> "MILLI"
    VaultBankKind.VISA -> "VISA"
}

@Composable
fun UnifiedBankCardFace(
    bank: VaultBankKind,
    label: String,
    panDisplay: String,
    expiryDisplay: String,
    holderDisplay: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    revealed: Boolean = false,
    selected: Boolean = false,
    onCardClick: (() -> Unit)? = null,
    onToggleReveal: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    val accent = bankCardAccentColor(bank)
    val shape = RoundedCornerShape(14.dp)
    val borderColor = if (selected) accent.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.12f)
    val sizeMod = if (compact) modifier.fillMaxWidth() else modifier.fillMaxWidth().aspectRatio(ISO_7810_ID1_RATIO)

    Box(
        modifier = sizeMod
            .clip(shape)
            .background(bankCardBrush(bank))
            .border(if (selected) 1.4.dp else 0.75.dp, borderColor, shape)
            .then(if (onCardClick != null) Modifier.clickable(onClick = onCardClick) else Modifier),
    ) {
        BankSurfaceArtworkOverlay(bank = bank, modifier = Modifier.matchParentSize())
        if (!compact) {
            Image(
                painter = painterResource(id = R.drawable.ic_vpass_mask),
                contentDescription = null,
                colorFilter = ColorFilter.tint(Color.White),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 10.dp)
                    .size(56.dp)
                    .alpha(0.045f),
            )
        }
        UnifiedCardInnerColumn(
            bank = bank,
            label = label,
            panDisplay = panDisplay,
            expiryDisplay = expiryDisplay,
            holderDisplay = holderDisplay,
            accent = accent,
            compact = compact,
            revealed = revealed,
            selected = selected,
            onToggleReveal = onToggleReveal,
            onDelete = onDelete,
        )
    }
}

@Composable
private fun UnifiedCardInnerColumn(
    bank: VaultBankKind,
    label: String,
    panDisplay: String,
    expiryDisplay: String,
    holderDisplay: String,
    accent: Color,
    compact: Boolean,
    revealed: Boolean,
    selected: Boolean,
    onToggleReveal: (() -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .then(if (compact) Modifier.fillMaxWidth() else Modifier.fillMaxSize())
            .padding(
                start = if (bank == VaultBankKind.SENAGAT_BANK) 22.dp else 16.dp,
                end = 14.dp,
                top = if (compact) 10.dp else 14.dp,
                bottom = if (compact) 10.dp else 14.dp,
            ),
        verticalArrangement = if (compact) Arrangement.spacedBy(4.dp) else Arrangement.SpaceBetween,
    ) {
        CardTopHeaderRow(
            bank = bank,
            label = label,
            accent = accent,
            compact = compact,
            revealed = revealed,
            selected = selected,
            onToggleReveal = onToggleReveal,
            onDelete = onDelete,
        )
        if (!compact) {
            CardChipAndNfcRow(bank = bank)
        }
        Text(
            text = panDisplay,
            color = Color.White,
            style = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontFeatureSettings = "tnum",
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 14.sp else 18.sp,
                letterSpacing = if (compact) 1.sp else 1.6.sp,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        CardBottomFooterRow(bank, expiryDisplay, holderDisplay, compact)
    }
}

@Composable
private fun CardChipAndNfcRow(bank: VaultBankKind) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EmvMetallicChip(platinum = bank == VaultBankKind.SENAGAT_BANK || bank == VaultBankKind.OTHER)
        Icon(
            imageVector = Icons.Outlined.Contactless,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.72f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun CardTopHeaderRow(
    bank: VaultBankKind,
    label: String,
    accent: Color,
    compact: Boolean,
    revealed: Boolean,
    selected: Boolean,
    onToggleReveal: (() -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f).padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (bank == VaultBankKind.SENAGAT_BANK) {
                SenagatStarEmblem(modifier = Modifier.size(if (compact) 16.dp else 20.dp))
            }
            val resolvedTitle = label.trim()
                .takeIf { it.isNotEmpty() && it != bank.name }
                ?: defaultBankTitle(bank)
            Text(
                text = resolvedTitle,
                color = if (bank == VaultBankKind.SENAGAT_BANK) Color(0xFFFDE68A) else Color.White,
                fontWeight = FontWeight.SemiBold,
                style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        CardHeaderActions(bank, accent, compact, revealed, selected, onToggleReveal, onDelete)
    }
}

@Composable
private fun CardHeaderActions(
    bank: VaultBankKind,
    accent: Color,
    compact: Boolean,
    revealed: Boolean,
    selected: Boolean,
    onToggleReveal: (() -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        CardNetworkBadge(bank = bank, accent = accent, compact = compact)
        if (selected) {
            Box(
                modifier = Modifier.size(22.dp).clip(CircleShape).background(accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Check, null, tint = CyberPalette.Obsidian, modifier = Modifier.size(14.dp))
            }
        }
        if (onToggleReveal != null) {
            CardCornerActionIcon(
                icon = if (revealed) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                contentDescription = stringResource(if (revealed) R.string.btn_hide else R.string.btn_reveal),
                tint = Color.White.copy(alpha = 0.85f),
                onClick = onToggleReveal,
            )
        }
        if (onDelete != null) {
            CardCornerActionIcon(
                icon = Icons.Outlined.DeleteOutline,
                contentDescription = stringResource(R.string.btn_delete),
                tint = CyberPalette.Coral.copy(alpha = 0.9f),
                onClick = onDelete,
            )
        }
    }
}

@Composable
private fun CardNetworkBadge(
    bank: VaultBankKind,
    accent: Color,
    compact: Boolean,
) {
    if (bank == VaultBankKind.VISA) {
        Text(
            text = "VISA",
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = if (compact) 14.sp else 17.sp,
            letterSpacing = 1.sp,
        )
    } else {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = accent.copy(alpha = 0.16f),
            border = BorderStroke(0.75.dp, accent.copy(alpha = 0.45f)),
        ) {
            Text(
                text = badgeBankTitle(bank),
                color = accent,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun CardCornerActionIcon(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(7.dp),
        color = Color.Black.copy(alpha = 0.32f),
        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.16f)),
        modifier = Modifier.size(28.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(15.dp))
        }
    }
}

@Composable
private fun CardBottomFooterRow(
    bank: VaultBankKind,
    expiryDisplay: String,
    holderDisplay: String,
    compact: Boolean,
) {
    val holderFallback = stringResource(R.string.vault_card_holder_default)
    if (compact) {
        Text(
            text = "$expiryDisplay · ${holderDisplay.ifBlank { holderFallback }}",
            color = Color.White.copy(alpha = 0.82f),
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
    ) {
        CardValidThruColumn(expiryDisplay = expiryDisplay)
        Spacer(modifier = Modifier.size(16.dp))
        Text(
            text = holderDisplay.ifBlank { holderFallback },
            color = Color.White.copy(alpha = 0.88f),
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.6.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CardValidThruColumn(expiryDisplay: String) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = stringResource(R.string.vault_card_valid_thru),
            color = Color.White.copy(alpha = 0.55f),
            fontSize = 8.sp,
            letterSpacing = 0.8.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = expiryDisplay,
            color = Color.White.copy(alpha = 0.92f),
            style = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontFeatureSettings = "tnum",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            maxLines = 1,
        )
    }
}
