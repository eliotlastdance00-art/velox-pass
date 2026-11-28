package tm.veloxpass.feature.vault

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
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
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = CyberPalette.CardSurface,
                border = BorderStroke(1.dp, CyberPalette.Hairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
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
                                .clip(RoundedCornerShape(9.dp))
                                .background(
                                    if (selected) CyberPalette.Cyan.copy(alpha = 0.16f) else Color.Transparent,
                                )
                                .clickable { viewModel.selectSection(section) }
                                .padding(vertical = 9.dp, horizontal = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                color = if (selected) CyberPalette.Cyan else CyberPalette.TextSecondary,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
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
                    var editing by remember(p.id) { mutableStateOf(false) }
                    if (editing) {
                        EditPassengerDialog(
                            passenger = p,
                            vm = viewModel,
                            onDismiss = { editing = false },
                        )
                    }
                    CyberCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (cloak) stringResource(R.string.tickets_passenger_hidden) else "${p.name} ${p.surname}",
                                    color = CyberPalette.TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                )
                                val docDisplay = listOf(p.identityPrefix, if (cloak) "••••" else p.identityNumber)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" ")
                                Text(
                                    text = "${p.dobIso} · ${p.gender} · $docDisplay",
                                    color = CyberPalette.TextSecondary,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { editing = true }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Edit,
                                        contentDescription = stringResource(R.string.btn_edit),
                                        tint = CyberPalette.Cyan,
                                    )
                                }
                                IconButton(onClick = { viewModel.deletePassenger(p.id) }) {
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
                        stringResource(
                            if (card.bank == VaultBankKind.ALTYN_ASYR) R.string.vault_bank_altyn_asyr else R.string.vault_bank_senagat,
                        ).uppercase(),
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
                        modifier = Modifier.weight(1f),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = onToggleReveal) {
                            Text(
                                stringResource(if (revealed) R.string.btn_hide else R.string.btn_reveal),
                                color = accent,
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
    }
}

