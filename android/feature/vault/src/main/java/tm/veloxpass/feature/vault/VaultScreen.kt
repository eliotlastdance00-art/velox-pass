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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import tm.veloxpass.core.model.AppFeatures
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
            onDismiss = { showAddCardSheet = false },
        )
    }

    if (showAddPassengerSheet) {
        AddPassengerBottomSheet(
            vm = viewModel,
            errorMessage = state.errorMessage,
            onDismiss = { showAddPassengerSheet = false },
        )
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
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        if (!showAddCardSheet && !showAddPassengerSheet) {
            state.errorMessage?.let { item { ErrorBanner(it) } }
        }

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
                item {
                    Button(
                        onClick = { showAddCardSheet = true },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CyberPalette.Cyan,
                            contentColor = CyberPalette.Obsidian,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.vault_add_card),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
            VaultSection.PASSENGERS -> {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = viewModel::syncCloudPassengers,
                            enabled = !state.syncingPassengers,
                            border = BorderStroke(1.dp, CyberPalette.Cyan.copy(alpha = 0.5f)),
                            modifier = Modifier.weight(1f),
                        ) {
                            if (state.syncingPassengers) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = CyberPalette.Cyan,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.CloudSync,
                                    contentDescription = null,
                                    tint = CyberPalette.Cyan,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.vault_sync_pax_railway),
                                color = CyberPalette.Cyan,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Button(
                            onClick = { showAddPassengerSheet = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CyberPalette.Cyan,
                                contentColor = CyberPalette.Obsidian,
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.vault_add_passenger_btn),
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (state.passengers.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.vault_pax_saved_hdr, state.passengers.size),
                                color = CyberPalette.TextSecondary,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            CyberStatusChip(
                                label = "● ${stringResource(R.string.vault_pax_autofill_badge)}",
                                color = CyberPalette.Cyan,
                            )
                        }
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
                    val initials = listOf(p.name, p.surname)
                        .mapNotNull { it.trim().firstOrNull()?.uppercaseChar() }
                        .joinToString("")
                        .ifBlank { "P" }
                    val isChild = p.tariff.equals("child", ignoreCase = true) ||
                        p.tariff.equals("infant", ignoreCase = true)
                    val tierColor = if (isChild) CyberPalette.Amber else CyberPalette.Emerald
                    val tierLabel = stringResource(
                        if (isChild) R.string.vault_pax_child_badge else R.string.vault_pax_adult_badge,
                    )
                    val docDisplay = listOf(p.identityPrefix, if (cloak) "••••" else p.identityNumber)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                    CyberCard(borderColor = CyberPalette.Hairline) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .background(CyberPalette.Cyan.copy(alpha = 0.14f))
                                        .border(1.dp, CyberPalette.Cyan.copy(alpha = 0.4f), CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = if (cloak) "••" else initials,
                                        color = CyberPalette.Cyan,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = if (cloak) stringResource(R.string.tickets_passenger_hidden) else "${p.name} ${p.surname}",
                                            color = CyberPalette.TextPrimary,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        CyberStatusChip(label = tierLabel, color = tierColor)
                                    }
                                    Text(
                                        text = p.dobIso,
                                        color = CyberPalette.TextSecondary,
                                        fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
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
                        if (docDisplay.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = CyberPalette.ElevatedSurface,
                                border = BorderStroke(1.dp, CyberPalette.Hairline),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Badge,
                                        contentDescription = null,
                                        tint = CyberPalette.Cyan,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = docDisplay,
                                        color = CyberPalette.TextPrimary,
                                        fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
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
