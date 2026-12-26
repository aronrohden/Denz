package dk.rohden.denz.exercises.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.DurationStepper
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.NameError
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
    DenzScaffold(
        title = stringResource(title),
        modifier = modifier,
        navigationIcon = {
            DenzIconButton(
                icon = DenzIcons.NavigateUp.drawable,
                label = stringResource(R.string.action_navigate_up),
                onClick = onNavigateUp,
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            if (uiState.loaded && !uiState.missing) {
                Column(
                    modifier =
                        Modifier
                            .cappedContentWidth()
                            .align(Alignment.TopCenter)
                            .consumeWindowInsets(padding)
                            .imePadding()
                            .verticalScroll(rememberScrollState())
                            .padding(padding)
                            .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    NameField(uiState, onNameChange)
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
                }
            }
        }
    }
}

// Below a day the hours say it all.
@Composable
private fun recoveryInDays(hours: Int): String? = recoveryText(hours).takeIf { daysAndHours(hours) != null }

@Composable
private fun NameField(
    uiState: MuscleGroupEditorUiState,
    onNameChange: (String) -> Unit,
) {
    // Typed text is shown at once, without the round trip through the view model.
    var name by rememberSaveable { mutableStateOf(uiState.name) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) { if (uiState.isNew && name.isEmpty()) focus.requestFocus() }
    val error = uiState.nameError?.message()
    OutlinedTextField(
        value = name,
        onValueChange = {
            val input = it.take(MAX_RETAINED_NAME_LENGTH)
            if (input != name) {
                name = input
                onNameChange(input)
            }
        },
        modifier =
            Modifier
                .fillMaxWidth()
                .focusRequester(focus)
                .semantics { if (error != null) error(error) },
        label = { Text(stringResource(R.string.muscle_group_name)) },
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        singleLine = true,
        keyboardOptions =
            KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
    )
}

@Composable
private fun NameError.message(): String =
    when (this) {
        NameError.EMPTY -> {
            stringResource(R.string.muscle_group_error_empty)
        }

        NameError.TOO_LONG -> {
            pluralStringResource(R.plurals.muscle_group_error_too_long, NAME_MAX_CODE_POINTS, NAME_MAX_CODE_POINTS)
        }

        NameError.INVALID_CHARACTERS -> {
            stringResource(R.string.muscle_group_error_invalid_characters)
        }

        NameError.DUPLICATE -> {
            stringResource(R.string.muscle_group_error_duplicate)
        }

        NameError.DUPLICATE_ARCHIVED -> {
            stringResource(R.string.muscle_group_error_duplicate_archived)
        }
    }
