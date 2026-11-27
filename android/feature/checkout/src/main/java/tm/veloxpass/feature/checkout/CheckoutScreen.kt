package tm.veloxpass.feature.checkout

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.data.formatDirhamTmt
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.ErrorBanner
import uniffi.velox_app_ffi.FfiBookingHold

@Composable
fun CheckoutScreen(
    hold: FfiBookingHold,
    onCompleted: () -> Unit,
    onBack: () -> Unit,
    viewModel: CheckoutViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(hold.holdId) {
        viewModel.attachHold(hold)
    }

    LaunchedEffect(state.completed) {
        if (state.completed) {
            onCompleted()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CyberCard(borderColor = CyberPalette.Emerald.copy(alpha = 0.5f)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = "${hold.summary.serviceNumber} · ${hold.summary.origin} → ${hold.summary.destination}",
                    color = CyberPalette.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
                CyberStatusChip(formatDirhamTmt(hold.totalDirham), CyberPalette.Emerald)
            }
            Text(
                text = "${hold.summary.departureAt} · ${hold.summary.unitLabel}",
                color = CyberPalette.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            state.remainingSecs?.let { secs ->
                Text("Payment timer: ${secs}s", color = CyberPalette.Amber, style = MaterialTheme.typography.labelMedium)
            }
        }

        if (state.busy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = CyberPalette.Cyan)
        }
        state.errorMessage?.let { ErrorBanner(it) }

        if (state.fallbackUrl != null) {
            val url = state.fallbackUrl.orEmpty()
            CyberCard(borderColor = CyberPalette.Amber) {
                Text("3DS Fallback URL Ready", color = CyberPalette.Amber, fontWeight = FontWeight.Bold)
                Button(
                    onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Amber),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Open Bank Verification", color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
                }
            }
        } else if (state.acsChallenge != null) {
            CyberCard(borderColor = CyberPalette.Cyan) {
                Text("3D-Secure SMS Verification", color = CyberPalette.Cyan, fontWeight = FontWeight.Bold)
                state.acsChallenge?.maskedPhone?.let {
                    Text("Sent to $it", color = CyberPalette.TextSecondary, style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(
                    value = state.otpCode,
                    onValueChange = viewModel::updateOtp,
                    label = { Text("3DS OTP Code") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = viewModel::submitOtp,
                    enabled = !state.busy,
                    colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Emerald),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Confirm 3DS Payment", color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
                }
            }
        } else {
            CyberCard {
                Text("Select Bank Card", color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                if (state.cards.isEmpty()) {
                    Text("No saved cards in Vault", color = CyberPalette.Amber)
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.cards) { card ->
                            FilterChip(
                                selected = state.selectedCardId == card.id,
                                onClick = { viewModel.selectCard(card.id) },
                                label = { Text("${card.label} ${card.maskedPan()}") },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = state.cvcOverride,
                        onValueChange = viewModel::updateCvc,
                        label = { Text("CVC") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = viewModel::pay,
                        enabled = !state.busy,
                        colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Emerald),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Pay ${formatDirhamTmt(hold.totalDirham)}", color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f)) {
                Text("Back", color = CyberPalette.TextSecondary)
            }
            OutlinedButton(
                onClick = { viewModel.cancelHold(onBack) },
                enabled = !state.busy,
                modifier = Modifier.weight(1f),
            ) {
                Text("Cancel Hold", color = CyberPalette.Coral)
            }
        }
    }
}
