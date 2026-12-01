package tm.veloxpass.feature.checkout

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberField
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalPrimaryButton

@Composable
internal fun CheckoutThreeDsOtpCard(
    maskedPhone: String?,
    otpCode: String,
    busy: Boolean,
    onOtpChange: (String) -> Unit,
    onSubmitOtp: () -> Unit,
) {
    CyberCard(borderColor = CyberPalette.Cyan.copy(alpha = 0.55f)) {
        Text(
            text = stringResource(R.string.checkout_3ds_sms),
            color = CyberPalette.Cyan,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        maskedPhone?.let {
            Text(
                text = stringResource(R.string.checkout_sent_to, it),
                color = CyberPalette.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        OtpSixDigitDisplay(otpCode = otpCode)
        CyberField(
            value = otpCode,
            onValueChange = onOtpChange,
            label = stringResource(R.string.checkout_otp_label),
            placeholder = "••••••",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            monospace = true,
        )
        TacticalPrimaryButton(
            text = stringResource(R.string.checkout_confirm_3ds),
            onClick = onSubmitOtp,
            enabled = !busy,
            icon = Icons.Outlined.Lock,
            containerColor = CyberPalette.Emerald,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun OtpSixDigitDisplay(otpCode: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        repeat(6) { idx ->
            val ch = otpCode.getOrNull(idx)
            val filled = ch != null
            val active = idx == otpCode.length
            val borderColor = when {
                active -> CyberPalette.Cyan
                filled -> CyberPalette.Emerald
                else -> CyberPalette.Hairline
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CyberPalette.TerminalWell)
                    .border(if (active || filled) 1.25.dp else 0.75.dp, borderColor, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = ch?.toString() ?: "•",
                    color = if (filled) CyberPalette.TextPrimary else CyberPalette.TextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
