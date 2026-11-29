package tm.veloxpass.feature.sniper

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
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

    val stepTitles = listOf(
        stringResource(R.string.sniper_step_route),
        stringResource(R.string.sniper_step_passengers),
        stringResource(R.string.task_step_confirm),
    )

    Scaffold(
        containerColor = CyberPalette.Obsidian,
        bottomBar = {
            Surface(
                color = CyberPalette.CardSurface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding(),
                ) {
                    HorizontalDivider(color = CyberPalette.Hairline)
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        state.errorMessage?.let { ErrorBanner(it) }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    if (state.step == 0) onCancel() else viewModel.setStep(state.step - 1)
                                },
                                enabled = !state.saving,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    text = stringResource(if (state.step == 0) R.string.sniper_cancel else R.string.sniper_back),
                                    color = CyberPalette.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Button(
                                onClick = {
                                    if (state.step < 2) viewModel.setStep(state.step + 1)
                                    else viewModel.submitTask(onDone)
                                },
                                enabled = !state.saving,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = CyberPalette.Cyan,
                                    contentColor = CyberPalette.Obsidian,
                                ),
                                modifier = Modifier.weight(1.3f),
                            ) {
                                Text(
                                    text = stringResource(if (state.step < 2) R.string.sniper_next else R.string.sniper_launch),
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.task_builder_title),
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                CyberStatusChip(
                    label = "${state.step + 1} / 3",
                    color = CyberPalette.Cyan,
                )
            }

            StepProgressHeader(
                currentStep = state.step,
                stepLabels = stepTitles,
                onStepClick = viewModel::setStep,
            )

            if (state.saving) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = CyberPalette.Cyan)
            }

            when (state.step) {
                0 -> StepRouteContent(state, viewModel, language, railLabel, airLabel)
                1 -> StepPassengersContent(state, viewModel)
                else -> StepTriggerPaymentContent(state, viewModel, language)
            }
        }
    }
}
