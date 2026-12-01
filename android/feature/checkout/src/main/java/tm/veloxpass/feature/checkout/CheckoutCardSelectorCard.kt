package tm.veloxpass.feature.checkout

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberField
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.designsystem.UnifiedBankCardFace
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.CurrencyDomain
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.model.VaultBankKind
import tm.veloxpass.core.model.formatMoneyAmount

@Composable
internal fun CheckoutCardSelectorCard(
    hold: BookingHoldDomain,
    state: CheckoutUiState,
    hasBankPageUrl: Boolean,
    onSelectCard: (String) -> Unit,
    onCvcChange: (String) -> Unit,
    onPayClick: () -> Unit,
    onOpenBankPage: () -> Unit,
) {
    CyberCard {
        Text(
            text = stringResource(R.string.checkout_select_card),
            color = CyberPalette.TextPrimary,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        if (state.cards.isEmpty()) {
            Text(
                text = stringResource(R.string.checkout_no_cards),
                color = CyberPalette.Amber,
                style = MaterialTheme.typography.bodySmall,
            )
            if (hasBankPageUrl) {
                TacticalPrimaryButton(
                    text = stringResource(R.string.checkout_pay_bank_web),
                    onClick = onOpenBankPage,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            CardMetalCarousel(
                cards = state.cards,
                selectedCardId = state.selectedCardId,
                onSelectCard = onSelectCard,
            )

            val selectedCard = state.cards.firstOrNull { it.id == state.selectedCardId }
            val isIntlHold = hold.currency != CurrencyDomain.TMT ||
                hold.checkoutUrl.contains(".com", ignoreCase = true) ||
                hold.checkoutUrl.contains(".tr", ignoreCase = true)
            if (isIntlHold && selectedCard != null && selectedCard.bank != VaultBankKind.VISA) {
                IntlCardCompatibilityNotice()
            }

            CyberField(
                value = state.cvcOverride,
                onValueChange = onCvcChange,
                label = stringResource(R.string.checkout_cvc),
                placeholder = "•••",
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                monospace = true,
            )
            TacticalPrimaryButton(
                text = stringResource(
                    R.string.checkout_pay_amount,
                    formatMoneyAmount(hold.totalDirham, hold.currency, hold.displayAmountMinor),
                ),
                onClick = onPayClick,
                enabled = !state.busy,
                icon = Icons.Outlined.Lock,
                containerColor = CyberPalette.Emerald,
                modifier = Modifier.fillMaxWidth(),
            )
            if (hasBankPageUrl) {
                TacticalSecondaryButton(
                    text = stringResource(R.string.checkout_pay_bank_web),
                    onClick = onOpenBankPage,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun CardMetalCarousel(
    cards: List<SavedCardProfile>,
    selectedCardId: String,
    onSelectCard: (String) -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(cards, key = { it.id }) { card ->
            val selected = card.id == selectedCardId
            val itemModifier = if (cards.size == 1) {
                Modifier.fillParentMaxWidth()
            } else {
                Modifier.width(276.dp)
            }
            UnifiedBankCardFace(
                bank = card.bank,
                label = card.label,
                panDisplay = card.maskedPan(),
                expiryDisplay = "${card.month}/${card.year}",
                holderDisplay = card.cardholder,
                selected = selected,
                onCardClick = { onSelectCard(card.id) },
                modifier = itemModifier,
            )
        }
    }
}

@Composable
private fun IntlCardCompatibilityNotice() {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = CyberPalette.Amber.copy(alpha = 0.1f),
        border = BorderStroke(0.75.dp, CyberPalette.Amber.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = CyberPalette.Amber,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(R.string.checkout_intl_card_warning),
                color = CyberPalette.Amber,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}
