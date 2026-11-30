package tm.veloxpass.feature.checkout

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.ErrorBanner
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.SecureScreenEffect
import tm.veloxpass.core.designsystem.TacticalDangerButton
import tm.veloxpass.core.designsystem.TacticalIconButton
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.designsystem.formatCountdownMmSs
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.formatMoneyAmount
import tm.veloxpass.core.security.BiometricHelper
import tm.veloxpass.core.security.TicketAlarmPlayer

@Composable
fun CheckoutScreen(
    hold: BookingHoldDomain,
    onCompleted: () -> Unit,
    onBack: () -> Unit,
    viewModel: CheckoutViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val activity = ctx as? FragmentActivity
    val bioTitle = stringResource(R.string.biometric_title)
    val bioSub = stringResource(R.string.biometric_subtitle)
    SecureScreenEffect(alwaysSecure = true)

    val webLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.refreshPaymentStatus()
    }

    LaunchedEffect(hold.holdId) {
        TicketAlarmPlayer.stopAlarm(ctx)
        viewModel.attachHold(hold)
    }

    LaunchedEffect(state.completed) {
        if (state.completed) {
            onCompleted()
        }
    }

    val hasBankPageUrl = BankWebViewConfig.resolveSafeHttpsUrl(hold.checkoutUrl) != null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = CyberPalette.CardSurface,
            border = BorderStroke(1.dp, CyberPalette.Hairline),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TacticalIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.sniper_back),
                    onClick = onBack,
                    tint = CyberPalette.TextPrimary,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.checkout_bank_web_title),
                            color = CyberPalette.TextPrimary,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(CyberPalette.Emerald),
                        )
                    }
                    Text(
                        text = stringResource(R.string.checkout_in_app_gateway),
                        color = CyberPalette.TextSecondary,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                    )
                }
                state.remainingSecs?.let { secs ->
                    val timerColor = if (secs <= 60L) CyberPalette.Coral else CyberPalette.Amber
                    Surface(
                        shape = RoundedCornerShape(7.dp),
                        color = CyberPalette.ElevatedSurface,
                        border = BorderStroke(1.dp, CyberPalette.Hairline),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Outlined.Timer, contentDescription = null, tint = timerColor, modifier = Modifier.size(12.dp))
                            Text(
                                text = formatCountdownMmSs(secs),
                                color = timerColor,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                if (state.fallbackUrl != null) {
                    TacticalPrimaryButton(
                        text = stringResource(R.string.checkout_verify_short),
                        onClick = viewModel::refreshPaymentStatus,
                        icon = Icons.Outlined.CheckCircle,
                        containerColor = CyberPalette.Emerald,
                        modifier = Modifier.height(34.dp),
                    )
                }
            }
        }

        // Trip & Price Summary Card
        CyberCard(borderColor = CyberPalette.Hairline) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "${hold.summary.serviceNumber} · ${hold.summary.origin} → ${hold.summary.destination}",
                        color = CyberPalette.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${hold.summary.departureAt} · ${hold.summary.unitLabel}",
                        color = CyberPalette.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                CyberStatusChip(
                    formatMoneyAmount(hold.totalDirham, hold.currency, hold.displayAmountMinor),
                    CyberPalette.Emerald,
                )
            }
        }

        if (state.busy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = CyberPalette.Cyan)
        }
        state.errorMessage?.let { ErrorBanner(it) }

        if (state.fallbackUrl != null) {
            InAppThreeDsWebCard(
                url = state.fallbackUrl.orEmpty(),
                hasSavedCards = state.cards.isNotEmpty(),
                onSwitchToSavedCards = viewModel::switchToSavedCards,
                onOpenFullScreen = {
                    webLauncher.launch(AcsFallbackWebViewActivity.createIntent(ctx, state.fallbackUrl.orEmpty()))
                },
                onVerifyStatus = viewModel::refreshPaymentStatus,
            )
        } else if (state.acsChallenge != null) {
            CyberCard(borderColor = CyberPalette.Cyan) {
                Text(stringResource(R.string.checkout_3ds_sms), color = CyberPalette.Cyan, fontWeight = FontWeight.Bold)
                state.acsChallenge?.maskedPhone?.let {
                    Text(
                        text = stringResource(R.string.checkout_sent_to, it),
                        color = CyberPalette.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                // 6-box segmented OTP visual display
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    repeat(6) { idx ->
                        val ch = state.otpCode.getOrNull(idx)
                        val filled = ch != null
                        val active = idx == state.otpCode.length
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CyberPalette.Obsidian)
                                .border(
                                    width = if (active || filled) 1.5.dp else 1.dp,
                                    color = when {
                                        active -> CyberPalette.Cyan
                                        filled -> CyberPalette.Emerald
                                        else -> CyberPalette.Hairline
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = ch?.toString() ?: "•",
                                color = if (filled) CyberPalette.TextPrimary else CyberPalette.TextSecondary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = state.otpCode,
                    onValueChange = viewModel::updateOtp,
                    label = { Text(stringResource(R.string.checkout_otp_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TacticalPrimaryButton(
                    text = stringResource(R.string.checkout_confirm_3ds),
                    onClick = viewModel::submitOtp,
                    enabled = !state.busy,
                    icon = Icons.Outlined.Lock,
                    containerColor = CyberPalette.Emerald,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            CyberCard {
                Text(stringResource(R.string.checkout_select_card), color = CyberPalette.TextPrimary, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (state.cards.isEmpty()) {
                    Text(stringResource(R.string.checkout_no_cards), color = CyberPalette.Amber, style = MaterialTheme.typography.bodySmall)
                    if (hasBankPageUrl) {
                        TacticalPrimaryButton(
                            text = stringResource(R.string.checkout_pay_bank_web),
                            onClick = viewModel::openBankCheckoutPage,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.cards.forEach { card ->
                            val selected = state.selectedCardId == card.id
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) CyberPalette.SurfaceHover else CyberPalette.ElevatedSurface,
                                border = BorderStroke(1.dp, if (selected) CyberPalette.Cyan.copy(alpha = 0.65f) else CyberPalette.Hairline),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.selectCard(card.id) },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(CyberPalette.CardSurface),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Outlined.CreditCard, contentDescription = null, tint = if (selected) CyberPalette.Cyan else CyberPalette.TextSecondary, modifier = Modifier.size(16.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = card.label.ifBlank { card.bank.name },
                                            color = CyberPalette.TextPrimary,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = card.maskedPan(),
                                            color = CyberPalette.TextSecondary,
                                            fontFamily = FontFamily.Monospace,
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                    RadioButton(
                                        selected = selected,
                                        onClick = { viewModel.selectCard(card.id) },
                                        colors = RadioButtonDefaults.colors(
                                            selectedColor = CyberPalette.Cyan,
                                            unselectedColor = CyberPalette.TextMuted,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = state.cvcOverride,
                        onValueChange = viewModel::updateCvc,
                        label = { Text(stringResource(R.string.checkout_cvc)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TacticalPrimaryButton(
                        text = stringResource(
                            R.string.checkout_pay_amount,
                            formatMoneyAmount(hold.totalDirham, hold.currency, hold.displayAmountMinor),
                        ),
                        onClick = {
                            if (state.biometricRequired && activity != null) {
                                BiometricHelper.authenticate(
                                    activity = activity,
                                    title = bioTitle,
                                    subtitle = bioSub,
                                    onSuccess = viewModel::pay,
                                    onFailure = viewModel::setError,
                                )
                            } else {
                                viewModel.pay()
                            }
                        },
                        enabled = !state.busy,
                        icon = Icons.Outlined.Lock,
                        containerColor = CyberPalette.Emerald,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (hasBankPageUrl) {
                        TacticalSecondaryButton(
                            text = stringResource(R.string.checkout_pay_bank_web),
                            onClick = viewModel::openBankCheckoutPage,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TacticalSecondaryButton(
                text = stringResource(R.string.sniper_back),
                onClick = onBack,
                modifier = Modifier.weight(1f),
            )
            TacticalDangerButton(
                text = stringResource(R.string.checkout_cancel_hold),
                onClick = { viewModel.cancelHold(onBack) },
                enabled = !state.busy,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
