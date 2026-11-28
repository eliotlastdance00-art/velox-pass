package tm.veloxpass.feature.sniper

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.ErrorBanner
import tm.veloxpass.core.designsystem.LocationPickerDialog
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.StepProgressHeader
import tm.veloxpass.core.model.SchedulePrefill

@Composable
fun TaskBuilderScreen(
    prefill: SchedulePrefill?,
    railLabel: String,
    airLabel: String,
    pickLocationTitle: String,
    searchPlaceholder: String,
    closeLabel: String,
    onDone: () -> Unit,
    onCancel: () -> Unit,
    viewModel: TaskBuilderViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val language by viewModel.language.collectAsStateWithLifecycle()

    BackHandler(enabled = state.step > 0) {
        viewModel.setStep(state.step - 1)
    }

    LaunchedEffect(prefill) {
        if (prefill != null) {
            viewModel.applyPrefill(prefill)
        }
    }

    state.pickerTarget?.let {
        LocationPickerDialog(
            title = pickLocationTitle,
            searchHint = searchPlaceholder,
            closeLabel = closeLabel,
            items = viewModel.getLocationChoices(),
            onSelect = viewModel::selectLocation,
            onDismiss = viewModel::closePicker,
        )
    }

    if (state.showWagonMap) {
        WagonSeatMapDialog(
            closeLabel = closeLabel,
            loadLayout = viewModel::loadWagonLayout,
            onDismiss = { viewModel.setShowWagonMap(false) },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StepProgressHeader(
            currentStep = state.step,
            stepLabels = listOf(
                stringResource(R.string.sniper_step_route),
                stringResource(R.string.sniper_step_passengers),
                stringResource(R.string.sniper_step_criteria),
                stringResource(R.string.sniper_step_trigger),
            ),
        )

        if (state.saving) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = CyberPalette.Cyan)
        }
        state.errorMessage?.let { ErrorBanner(it) }

        when (state.step) {
            0 -> StepRouteContent(state, viewModel, language, railLabel, airLabel)
            1 -> StepPassengersContent(state, viewModel)
            2 -> StepCriteriaContent(state, viewModel)
            else -> StepTriggerPaymentContent(state, viewModel, language)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = {
                    if (state.step == 0) onCancel() else viewModel.setStep(state.step - 1)
                },
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = stringResource(if (state.step == 0) R.string.sniper_cancel else R.string.sniper_back),
                    color = CyberPalette.TextSecondary,
                )
            }
            Button(
                onClick = {
                    if (state.step < 3) viewModel.setStep(state.step + 1)
                    else viewModel.submitTask(onDone)
                },
                enabled = !state.saving,
                colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = stringResource(if (state.step < 3) R.string.sniper_next else R.string.sniper_launch),
                    color = CyberPalette.Obsidian,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
