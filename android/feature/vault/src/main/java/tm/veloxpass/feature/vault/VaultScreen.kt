package tm.veloxpass.feature.vault

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.ErrorBanner
import tm.veloxpass.core.designsystem.LocalGhostCloak
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.SecureScreenEffect
import tm.veloxpass.core.model.AppFeatures
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.model.VaultBankKind
import tm.veloxpass.core.security.BiometricHelper

@Composable
fun VaultScreen(
    accountsLabel: String,
    cardsLabel: String,
    passengersLabel: String,
    authAccountSlot: @Composable () -> Unit,
    viewModel: VaultViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val license by viewModel.licenseState.collectAsStateWithLifecycle()
    val cloak = LocalGhostCloak.current
    val activity = LocalContext.current as? FragmentActivity
    val bioTitle = stringResource(R.string.biometric_title)
    val bioSub = stringResource(R.string.biometric_subtitle)

    SecureScreenEffect(alwaysSecure = state.section == VaultSection.CARDS)

    val smsPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { viewModel.refreshReadiness() }

    fun runWithBiometric(action: () -> Unit) {
        if (state.biometricEnabled && activity != null) {
            BiometricHelper.authenticate(
                activity = activity,
                title = bioTitle,
                subtitle = bioSub,
                onSuccess = action,
                onFailure = viewModel::setError,
            )
        } else {
            action()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.section == VaultSection.ACCOUNTS,
                    onClick = { viewModel.selectSection(VaultSection.ACCOUNTS) },
                    label = { Text(accountsLabel) },
                )
                FilterChip(
                    selected = state.section == VaultSection.CARDS,
                    onClick = { viewModel.selectSection(VaultSection.CARDS) },
                    label = { Text(cardsLabel) },
                )
                FilterChip(
                    selected = state.section == VaultSection.PASSENGERS,
                    onClick = { viewModel.selectSection(VaultSection.PASSENGERS) },
                    label = { Text(passengersLabel) },
                )
            }
        }

        state.errorMessage?.let { item { ErrorBanner(it) } }

        when (state.section) {
            VaultSection.ACCOUNTS -> {
                item { authAccountSlot() }
                if (AppFeatures.LICENSE_GATE_ENABLED) {
                    item {
                        CyberCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(stringResource(R.string.vault_license), color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                                CyberStatusChip(license.status.name, CyberPalette.Cyan)
                            }
                            Text(
                                text = if (cloak) "ID: ••••••••••" else "ID: ${license.deviceId}",
                                color = CyberPalette.TextSecondary,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            OutlinedButton(onClick = viewModel::refreshLicense, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.vault_refresh_license), color = CyberPalette.Cyan)
                            }
                        }
                    }
                }
                item {
                    CyberCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(R.string.vault_auto_otp), color = CyberPalette.TextPrimary)
                            Switch(
                                checked = state.autoOtpEnabled,
                                onCheckedChange = { enabled ->
                                    viewModel.setAutoOtp(enabled)
                                    if (enabled) smsPermLauncher.launch(Manifest.permission.RECEIVE_SMS)
                                },
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(R.string.vault_biometric_lock), color = CyberPalette.TextPrimary)
                            Switch(checked = state.biometricEnabled, onCheckedChange = viewModel::setBiometric)
                        }
                    }
                }
                item { VaultReadinessAndAlarmCards(state, viewModel) }
            }
            VaultSection.CARDS -> {
                items(state.cards, key = { it.id }) { card ->
                    val revealed = !cloak && state.revealedCardIds.contains(card.id)
                    VisualBankCardItem(
                        card = card,
                        revealed = revealed,
                        cloak = cloak,
                        onToggleReveal = { runWithBiometric { viewModel.toggleRevealCard(card.id) } },
                        onDelete = { runWithBiometric { viewModel.deleteCard(card.id) } },
                    )
                }
                item { AddCardForm(viewModel, onAuthorize = ::runWithBiometric) }
            }
            VaultSection.PASSENGERS -> {
                item {
                    OutlinedButton(
                        onClick = viewModel::syncCloudPassengers,
                        enabled = !state.syncingPassengers,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (state.syncingPassengers) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = CyberPalette.Cyan)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(stringResource(R.string.vault_sync_pax_railway), color = CyberPalette.Cyan)
                    }
                }
                items(state.passengers, key = { it.id }) { p ->
                    CyberCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text(
                                    text = if (cloak) "PASSENGER HIDDEN" else "${p.name} ${p.surname}",
                                    color = CyberPalette.TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "${p.dobIso} · ${p.gender} · ${p.identityPrefix} ${if (cloak) "••••" else p.identityNumber}",
                                    color = CyberPalette.TextSecondary,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            OutlinedButton(onClick = { viewModel.deletePassenger(p.id) }) {
                                Text("×", color = CyberPalette.Coral)
                            }
                        }
                    }
                }
                item { AddPassengerForm(viewModel) }
            }
        }
    }
}

@Composable
private fun VisualBankCardItem(
    card: SavedCardProfile,
    revealed: Boolean,
    cloak: Boolean,
    onToggleReveal: () -> Unit,
    onDelete: () -> Unit,
) {
    val bgRes = if (card.bank == VaultBankKind.ALTYN_ASYR) R.drawable.card_bg_altyn_asyr else R.drawable.card_bg_senagat
    val accent = if (card.bank == VaultBankKind.ALTYN_ASYR) CyberPalette.Cyan else CyberPalette.Amber
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp)),
        shape = RoundedCornerShape(14.dp),
        color = CyberPalette.CardSurface,
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = bgRes),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .alpha(0.32f),
            )
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(card.label, color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                    CyberStatusChip(
                        if (card.bank == VaultBankKind.ALTYN_ASYR) "ALTYN ASYR" else "SENAGAT",
                        accent,
                    )
                }
                Text(
                    text = when {
                        cloak -> "•••• •••• •••• ••••"
                        revealed -> card.pan.chunked(4).joinToString(" ")
                        else -> card.maskedPan()
                    },
                    color = accent,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (revealed) "${card.month}/${card.year} · CVC ${card.cvc}" else "${card.month}/${card.year} · ${card.cardholder}",
                        color = CyberPalette.TextSecondary,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = onToggleReveal) {
                            Text(if (revealed) "Hide" else "Reveal", color = accent)
                        }
                        OutlinedButton(onClick = onDelete) {
                            Text("×", color = CyberPalette.Coral)
                        }
                    }
                }
            }
        }
    }
}

