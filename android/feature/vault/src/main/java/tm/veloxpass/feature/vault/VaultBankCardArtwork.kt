package tm.veloxpass.feature.vault

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import tm.veloxpass.core.designsystem.UnifiedBankCardFace
import tm.veloxpass.core.model.SavedCardProfile

@Composable
internal fun VisualBankCardItem(
    card: SavedCardProfile,
    revealed: Boolean,
    cloak: Boolean,
    onToggleReveal: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val panText = when {
        cloak -> "•••• •••• •••• ••••"
        revealed -> card.pan.filter(Char::isDigit).chunked(4).joinToString(" ")
        else -> {
            val tail = card.pan.filter(Char::isDigit).takeLast(4).padStart(4, '•')
            "•••• •••• •••• $tail"
        }
    }
    val expiryText = when {
        cloak -> "••/••"
        revealed -> "${card.month}/${card.year} · ${card.cvc}"
        else -> "${card.month}/${card.year}"
    }

    UnifiedBankCardFace(
        bank = card.bank,
        label = card.label,
        panDisplay = panText,
        expiryDisplay = expiryText,
        holderDisplay = if (cloak) "••••••••••" else card.cardholder,
        revealed = revealed,
        onCardClick = onToggleReveal,
        onToggleReveal = onToggleReveal,
        onDelete = onDelete,
        modifier = modifier,
    )
}
