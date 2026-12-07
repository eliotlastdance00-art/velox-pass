package tm.veloxpass.feature.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberField
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.ErrorBanner
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.model.MrzPassportParser
import tm.veloxpass.core.model.ParsedPassportMrz

@Composable
internal fun MrzQuickFillDialog(
    onDismiss: () -> Unit,
    onApplied: (ParsedPassportMrz, String) -> Unit,
) {
    var rawMrz by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    val invalidMsg = stringResource(R.string.vault_mrz_invalid)
    val checksumWarn = stringResource(R.string.vault_mrz_checksum_warn)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CyberPalette.CardSurface,
        title = {
            Text(
                text = stringResource(R.string.vault_mrz_dialog_title),
                color = CyberPalette.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.vault_mrz_hint),
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                errorText?.let { ErrorBanner(it) }
                CyberField(
                    value = rawMrz,
                    onValueChange = {
                        rawMrz = it
                        errorText = null
                    },
                    label = "MRZ (TD3)",
                    placeholder = "P<TKM... A1234567...",
                    monospace = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    fieldHeight = 88.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TacticalPrimaryButton(
                text = stringResource(R.string.vault_mrz_apply_btn),
                onClick = {
                    val parsed = MrzPassportParser.parseTd3(rawMrz)
                    if (parsed == null) {
                        errorText = invalidMsg
                    } else {
                        onApplied(parsed, checksumWarn)
                    }
                },
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.sniper_cancel), color = CyberPalette.TextSecondary)
            }
        },
    )
}
