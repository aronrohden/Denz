package dk.rohden.denz.exercises.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.PickerOption
import dk.rohden.denz.designsystem.SearchPickerSheet
import dk.rohden.denz.designsystem.SelectOption
import dk.rohden.denz.domain.exercise.ExistingName
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.validateName

private const val MAX_VARIATIONS = 2

@Composable
internal fun VariationPicker(
    uiState: ExerciseEditorUiState,
    onChoose: (String) -> Unit,
    onAdd: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val full = uiState.variations.size >= MAX_VARIATIONS
    SearchPickerSheet(
        title = stringResource(R.string.exercise_variation_picker_title),
        searchLabel = stringResource(R.string.exercise_variation_search),
        options = pickerOptions(uiState.variationChoices, uiState.variations, full),
        onChoose = {
            onChoose(it)
            onDismiss()
        },
        onDismiss = onDismiss,
        note = if (full) stringResource(R.string.exercise_variations_full) else null,
    ) { query, matched ->
        if (!full && !matched) {
            AddEntry(query, uiState.variationNames, R.string.variation_error_duplicate_archived) {
                onAdd(it)
                onDismiss()
            }
        }
    }
}

/** Picks the muscle group of one role. Those tagged in another role cannot be picked again. */
@Composable
internal fun MusclePicker(
    title: String,
    uiState: ExerciseEditorUiState,
    onChoose: (String) -> Unit,
    onAdd: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    SearchPickerSheet(
        title = title,
        searchLabel = stringResource(R.string.exercise_muscle_search),
        options = pickerOptions(uiState.muscleChoices, uiState.muscles, full = false),
        onChoose = {
            onChoose(it)
            onDismiss()
        },
        onDismiss = onDismiss,
    ) { query, matched ->
        if (!matched) {
            AddEntry(query, uiState.muscleNames, R.string.muscle_group_error_duplicate_archived) {
                onAdd(it)
                onDismiss()
            }
        }
    }
}

@Composable
private fun pickerOptions(
    choices: List<SelectOption>,
    chosen: List<SelectOption>,
    full: Boolean,
): List<PickerOption> {
    val chosenIds = chosen.map { it.id }.toSet()
    val alreadyChosen = stringResource(R.string.exercise_already_chosen)
    return choices.map {
        val taken = it.id in chosenIds
        PickerOption(it, enabled = !taken && !full, supportingText = alreadyChosen.takeIf { taken })
    }
}

/** Offers to add the searched text as a new item, or says why it cannot be one. */
@Composable
private fun AddEntry(
    query: String,
    existing: List<ExistingName>,
    duplicateArchivedError: Int,
    onAdd: (String) -> Unit,
) {
    when (val result = validateName(query, existing)) {
        is NameResult.Valid -> {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { onAdd(result.name) }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(DenzIcons.Add.drawable), contentDescription = null)
                Text(
                    text = stringResource(R.string.exercise_picker_add, result.name),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        is NameResult.Invalid -> {
            val message =
                when (result.error) {
                    NameError.DUPLICATE_ARCHIVED -> {
                        stringResource(duplicateArchivedError)
                    }

                    NameError.TOO_LONG -> {
                        pluralStringResource(R.plurals.item_error_too_long, NAME_MAX_CODE_POINTS, NAME_MAX_CODE_POINTS)
                    }

                    NameError.EMPTY, NameError.INVALID_CHARACTERS, NameError.DUPLICATE -> {
                        null
                    }
                }
            if (message != null) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                )
            }
        }
    }
}
