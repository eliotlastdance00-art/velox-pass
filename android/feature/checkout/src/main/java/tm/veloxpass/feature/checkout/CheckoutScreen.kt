package tm.veloxpass.feature.checkout

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.SecureScreenEffect
import tm.veloxpass.core.designsystem.TacticalDangerButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.model.BookingHoldDomain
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

    // Attach synchronously in composition so any effect below (and the WebView
    // callback) always sees a hold — otherwise the first reconcile is a no-op.
    remember(hold.holdId) { viewModel.attachHold(hold) }

    LaunchedEffect(hold.holdId) {
        TicketAlarmPlayer.stopAlarm(ctx)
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

        // Never claim success we cannot prove: the bank has not confirmed yet.
        if (state.awaitingBankConfirmation && !state.completed) {
            PaymentUnconfirmedBanner(
                onOpenBankPage = {
                    val url = state.fallbackUrl
                    if (url.isNullOrBlank()) onOpenBankPage() else onOpenFullScreen()
                },
                onVerify = onVerify,
            )
        }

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
private fun PaymentUnconfirmedBanner(
    onOpenBankPage: () -> Unit,
    onVerify: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = CyberPalette.CardSurface,
        border = BorderStroke(1.dp, CyberPalette.Amber.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.err_payment_unconfirmed),
                color = CyberPalette.TextPrimary,
                fontSize = 12.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TacticalSecondaryButton(
                    text = stringResource(R.string.sniper_continue_payment),
                    onClick = onOpenBankPage,
                    modifier = Modifier.weight(1f),
                )
                TacticalPrimaryButton(
                    text = stringResource(R.string.sniper_verify_payment),
                    onClick = onVerify,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
