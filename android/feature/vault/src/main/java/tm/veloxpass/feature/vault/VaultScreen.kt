package tm.veloxpass.feature.vault

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.designsystem.TacticalSectionLabel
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

    var showAddCardSheet by remember { mutableStateOf(false) }
    var showAddPassengerSheet by remember { mutableStateOf(false) }
    var editingPassengerId by remember { mutableStateOf<String?>(null) }
    val editingPassenger = state.passengers.firstOrNull { it.id == editingPassengerId }

    SecureScreenEffect(alwaysSecure = state.section == VaultSection.CARDS)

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

    if (showAddCardSheet) {
        AddCardBottomSheet(
            vm = viewModel,
            errorMessage = state.errorMessage,
            onAuthorize = ::runWithBiometric,
            onDismiss = {
                viewModel.clearError()
                showAddCardSheet = false
            },
        )
    }

    if (showAddPassengerSheet) {
        AddPassengerBottomSheet(
            vm = viewModel,
            errorMessage = state.errorMessage,
            onDismiss = {
                viewModel.clearError()
                showAddPassengerSheet = false
            },
        )
    }

    if (editingPassenger != null) {
        EditPassengerDialog(
            passenger = editingPassenger,
            errorMessage = state.errorMessage,
            vm = viewModel,
            onDismiss = {
                viewModel.clearError()
                editingPassengerId = null
            },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF0C0F14))
                    .border(1.dp, CyberPalette.Hairline, RoundedCornerShape(10.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                listOf(
                    VaultSection.ACCOUNTS to accountsLabel,
                    VaultSection.CARDS to cardsLabel,
                    VaultSection.PASSENGERS to passengersLabel,
                ).forEach { (section, label) ->
                    val selected = state.section == section
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (selected) CyberPalette.ElevatedSurface else Color.Transparent)
                            .then(
                                if (selected) Modifier.border(1.dp, CyberPalette.BorderStrong, RoundedCornerShape(7.dp))
                                else Modifier,
                            )
                            .clickable { viewModel.selectSection(section) }
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = if (selected) CyberPalette.TextPrimary else CyberPalette.TextSecondary,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        if (!showAddCardSheet && !showAddPassengerSheet && editingPassenger == null) {
            state.errorMessage?.let { item { ErrorBanner(it) } }
        }

        when (state.section) {
            VaultSection.ACCOUNTS -> {
                item { authAccountSlot() }
                if (viewModel.licenseGateEnabled) {
                    item {
                        CyberCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.vault_license),
                                    color = CyberPalette.TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                )
                                CyberStatusChip(license.status.name, CyberPalette.Cyan)
                            }
                            Text(
                                text = if (cloak) "ID: ••••••••••" else "ID: ${license.deviceId}",
                                color = CyberPalette.TextSecondary,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            TacticalSecondaryButton(
                                text = stringResource(R.string.vault_refresh_license),
                                onClick = viewModel::refreshLicense,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                item { VaultReadinessCard(status = state.readiness, onRefresh = viewModel::refreshReadiness) }
                item { VaultSecurityAlertsCard(state = state, vm = viewModel) }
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
                item {
                    TacticalPrimaryButton(
                        text = stringResource(R.string.vault_add_card),
                        onClick = {
                            viewModel.clearError()
                            showAddCardSheet = true
                        },
                        icon = Icons.Outlined.Add,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            VaultSection.PASSENGERS -> {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TacticalSecondaryButton(
                            text = stringResource(R.string.vault_sync_pax_railway),
                            onClick = viewModel::syncCloudPassengers,
                            enabled = !state.syncingPassengers,
                            icon = if (state.syncingPassengers) null else Icons.Outlined.CloudSync,
                            modifier = Modifier.weight(1f),
                        )
                        TacticalPrimaryButton(
                            text = stringResource(R.string.vault_add_passenger_btn),
                            onClick = {
                                viewModel.clearError()
                                showAddPassengerSheet = true
                            },
                            icon = Icons.Outlined.Add,
                            modifier = Modifier.weight(1f).height(40.dp),
                        )
                    }
                }
                if (state.passengers.isNotEmpty()) {
                    item {
                        TacticalSectionLabel(
                            text = stringResource(R.string.vault_pax_saved_hdr, state.passengers.size),
                        )
                    }
                }
                items(state.passengers, key = { it.id }) { p ->
                    VaultPassengerItemCard(
                        passenger = p,
                        cloak = cloak,
                        onEdit = {
                            viewModel.clearError()
                            editingPassengerId = p.id
                        },
                        onDelete = { viewModel.deletePassenger(p.id) },
                    )
                }
                item {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = CyberPalette.CardSurface,
                        border = BorderStroke(1.dp, CyberPalette.Hairline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = null,
                                tint = CyberPalette.Cyan,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.vault_pax_autofill_note),
                                color = CyberPalette.TextSecondary,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}
