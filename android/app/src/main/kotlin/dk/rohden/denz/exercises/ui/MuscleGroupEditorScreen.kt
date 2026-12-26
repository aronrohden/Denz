package dk.rohden.denz.exercises.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DurationStepper
import dk.rohden.denz.domain.exercise.RECOVERY_HOURS
import dk.rohden.denz.domain.exercise.daysAndHours

/** [onMissing] is called when the group to be edited does not exist. */
@Composable
fun MuscleGroupEditorRoute(
    viewModel: MuscleGroupEditorViewModel,
    onNavigateUp: () -> Unit,
    onMissing: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val leave by rememberUpdatedState(onMissing)
    LaunchedEffect(uiState.missing) { if (uiState.missing) leave() }
    MuscleGroupEditorScreen(uiState, viewModel::changeName, viewModel::changeRecovery, onNavigateUp, modifier)
}

@Composable
fun MuscleGroupEditorScreen(
    uiState: MuscleGroupEditorUiState,
    onNameChange: (String) -> Unit,
    onRecoveryChange: (Int) -> Unit,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = if (uiState.isNew) R.string.muscle_group_new_title else R.string.muscle_group_title
    EditorScreen(stringResource(title), uiState.loaded && !uiState.missing, onNavigateUp, modifier) {
        NameField(
            storedName = uiState.name,
            isNew = uiState.isNew,
            error = uiState.nameError,
            duplicateArchivedError = R.string.muscle_group_error_duplicate_archived,
            onNameChange = onNameChange,
        )
        val spoken = spokenHours(uiState.recoveryHours)
        DurationStepper(
            label = stringResource(R.string.muscle_group_recovery),
            value = uiState.recoveryHours,
            min = RECOVERY_HOURS.first,
            max = RECOVERY_HOURS.last,
            valueText = stringResource(R.string.duration_hours, uiState.recoveryHours),
            spokenValue = spoken,
            supportingText = recoveryInDays(uiState.recoveryHours),
            onValueChange = onRecoveryChange,
            modifier = Modifier.fillMaxWidth(),
        )
        UsageText(uiState.usedBy)
    }
}

// Below a day the hours say it all.
@Composable
private fun recoveryInDays(hours: Int): String? = recoveryText(hours).takeIf { daysAndHours(hours) != null }
