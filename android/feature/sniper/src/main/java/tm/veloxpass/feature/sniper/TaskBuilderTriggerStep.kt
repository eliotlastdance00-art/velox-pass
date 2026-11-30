package tm.veloxpass.feature.sniper

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.model.AppLanguage

@Composable
fun StepTriggerPaymentContent(
    state: TaskBuilderUiState,
    vm: TaskBuilderViewModel,
    language: AppLanguage,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TaskBuilderTriggerCard(state = state, vm = vm, language = language)
        TaskBuilderPreferencesCard(state = state, vm = vm)
        TaskBuilderPaymentCard(state = state, vm = vm)

        TacticalSecondaryButton(
            text = "${stringResource(R.string.task_advanced_toggle)} ${if (state.showAdvanced) "▲" else "▼"}",
            onClick = vm::toggleShowAdvanced,
            modifier = Modifier.fillMaxWidth(),
        )

        AnimatedVisibility(visible = state.showAdvanced) {
            TaskBuilderAdvancedCard(state = state, vm = vm, language = language)
        }
    }
}
