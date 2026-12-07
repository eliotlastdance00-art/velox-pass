package tm.veloxpass.feature.checkout

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
        if (state.completed) onCompleted()
    }

    val hasBankPageUrl = BankWebViewConfig.resolveSafeHttpsUrl(hold.checkoutUrl) != null

    CheckoutBodyContent(
        hold = hold,
        state = state,
        hasBankPageUrl = hasBankPageUrl,
        onBack = onBack,
        onVerify = viewModel::refreshPaymentStatus,
        onSwitchToSavedCards = viewModel::switchToSavedCards,
        onOpenFullScreen = {
            webLauncher.launch(AcsFallbackWebViewActivity.createIntent(ctx, state.fallbackUrl.orEmpty()))
        },
        onOtpChange = viewModel::updateOtp,
        onSubmitOtp = viewModel::submitOtp,
        onSelectCard = viewModel::selectCard,
        onSwitchBackupCard = viewModel::switchToBackupCard,
        onCvcChange = viewModel::updateCvc,
        onPayClick = {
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
        onOpenBankPage = viewModel::openBankCheckoutPage,
        onCancelHold = { viewModel.cancelHold(onBack) },
    )
}

@Composable
private fun CheckoutBodyContent(
    hold: BookingHoldDomain,
    state: CheckoutUiState,
    hasBankPageUrl: Boolean,
    onBack: () -> Unit,
    onVerify: () -> Unit,
    onSwitchToSavedCards: () -> Unit,
    onOpenFullScreen: () -> Unit,
    onOtpChange: (String) -> Unit,
    onSubmitOtp: () -> Unit,
    onSelectCard: (String) -> Unit,
    onSwitchBackupCard: () -> Unit,
    onCvcChange: (String) -> Unit,
    onPayClick: () -> Unit,
    onOpenBankPage: () -> Unit,
    onCancelHold: () -> Unit,
) {
    val backupCard = CheckoutRescueHelper.pickBackupCard(hold, state.cards, state.selectedCardId)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CheckoutHeaderBar(
            remainingSecs = state.remainingSecs,
            showVerifyButton = state.fallbackUrl != null,
            onBack = onBack,
            onVerify = onVerify,
        )
        CheckoutTripSummaryCard(hold = hold)

        CheckoutRescueAndErrorSection(
            state = state,
            backupLast4 = backupCard?.pan?.takeLast(4),
            hasBankPageUrl = hasBankPageUrl,
            onOpenBankPage = onOpenBankPage,
            onSwitchBackupCard = onSwitchBackupCard,
        )

        CheckoutPaymentStepContent(
            hold = hold,
            state = state,
            hasBankPageUrl = hasBankPageUrl,
            onSwitchToSavedCards = onSwitchToSavedCards,
            onOpenFullScreen = onOpenFullScreen,
            onVerify = onVerify,
            onOtpChange = onOtpChange,
            onSubmitOtp = onSubmitOtp,
            onSelectCard = onSelectCard,
            onCvcChange = onCvcChange,
            onPayClick = onPayClick,
            onOpenBankPage = onOpenBankPage,
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TacticalSecondaryButton(
                text = stringResource(R.string.sniper_back),
                onClick = onBack,
                modifier = Modifier.weight(1f),
            )
            TacticalDangerButton(
                text = stringResource(R.string.checkout_cancel_hold),
                onClick = onCancelHold,
                enabled = !state.busy,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun CheckoutHeaderBar(
    remainingSecs: Long?,
    showVerifyButton: Boolean,
    onBack: () -> Unit,
    onVerify: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = CyberPalette.CardSurface,
        border = BorderStroke(0.75.dp, CyberPalette.Hairline),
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
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(CyberPalette.Emerald))
                }
                Text(
                    text = stringResource(R.string.checkout_in_app_gateway),
                    color = CyberPalette.TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                )
            }
            remainingSecs?.let { secs -> CheckoutTimerPill(secs = secs) }
            if (showVerifyButton) {
                TacticalPrimaryButton(
                    text = stringResource(R.string.checkout_verify_short),
                    onClick = onVerify,
                    icon = Icons.Outlined.CheckCircle,
                    containerColor = CyberPalette.Emerald,
                    modifier = Modifier.height(34.dp),
                )
            }
        }
    }
}

@Composable
private fun CheckoutTimerPill(secs: Long) {
    val timerColor = if (secs <= 60L) CyberPalette.Coral else CyberPalette.Amber
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = CyberPalette.ElevatedSurface,
        border = BorderStroke(0.75.dp, CyberPalette.Hairline),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Outlined.Timer, null, tint = timerColor, modifier = Modifier.size(12.dp))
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

@Composable
private fun CheckoutTripSummaryCard(hold: BookingHoldDomain) {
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
}

@Composable
private fun CheckoutPaymentStepContent(
    hold: BookingHoldDomain,
    state: CheckoutUiState,
    hasBankPageUrl: Boolean,
    onSwitchToSavedCards: () -> Unit,
    onOpenFullScreen: () -> Unit,
    onVerify: () -> Unit,
    onOtpChange: (String) -> Unit,
    onSubmitOtp: () -> Unit,
    onSelectCard: (String) -> Unit,
    onCvcChange: (String) -> Unit,
    onPayClick: () -> Unit,
    onOpenBankPage: () -> Unit,
) {
    when {
        state.fallbackUrl != null -> InAppThreeDsWebCard(
            url = state.fallbackUrl.orEmpty(),
            hasSavedCards = state.cards.isNotEmpty(),
            onSwitchToSavedCards = onSwitchToSavedCards,
            onOpenFullScreen = onOpenFullScreen,
            onVerifyStatus = onVerify,
        )
        state.acsChallenge != null -> CheckoutThreeDsOtpCard(
            maskedPhone = state.acsChallenge?.maskedPhone,
            otpCode = state.otpCode,
            busy = state.busy,
            onOtpChange = onOtpChange,
            onSubmitOtp = onSubmitOtp,
        )
        else -> CheckoutCardSelectorCard(
            hold = hold,
            state = state,
            hasBankPageUrl = hasBankPageUrl,
            onSelectCard = onSelectCard,
            onCvcChange = onCvcChange,
            onPayClick = onPayClick,
            onOpenBankPage = onOpenBankPage,
        )
    }
}

@Composable
private fun CheckoutRescueAndErrorSection(
    state: CheckoutUiState,
    backupLast4: String?,
    hasBankPageUrl: Boolean,
    onOpenBankPage: () -> Unit,
    onSwitchBackupCard: () -> Unit,
) {
    state.remainingSecs?.let { secs ->
        if (CheckoutRescueHelper.isUrgentHoldExpiry(secs)) {
            CheckoutUrgentRescueBanner(
                remainingSecs = secs,
                hasBankPageUrl = hasBankPageUrl && state.fallbackUrl == null,
                onOpenBankPage = onOpenBankPage,
            )
        }
    }
    if (state.busy) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = CyberPalette.Cyan)
    }
    state.errorMessage?.let { err ->
        ErrorBanner(err)
        if (!backupLast4.isNullOrBlank()) {
            TacticalSecondaryButton(
                text = stringResource(R.string.checkout_switch_backup_card_fmt, backupLast4),
                onClick = onSwitchBackupCard,
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun CheckoutUrgentRescueBanner(
    remainingSecs: Long,
    hasBankPageUrl: Boolean,
    onOpenBankPage: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = CyberPalette.Coral.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, CyberPalette.Coral.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.checkout_urgent_rescue_fmt, formatCountdownMmSs(remainingSecs)),
                color = CyberPalette.Coral,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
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
