package dk.rohden.denz.exercises.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.PickerOption
import dk.rohden.denz.designsystem.SearchPickerSheet
import dk.rohden.denz.domain.exercise.hasPbThreshold
import dk.rohden.denz.domain.exercise.recordsWeight

/** The equipment options; a tap on one opens its details. */
@Composable
internal fun EquipmentOptions(
    uiState: ExerciseEditorUiState,
    actions: ExerciseEditorActions,
    onAdd: () -> Unit,
) {
    val editable = !uiState.unsupported
    Column {
        Text(
            text = stringResource(R.string.exercise_equipment),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        uiState.options.forEach {
            EditorOptionRow(
                option = it,
                showConvention = uiState.trackingType.recordsWeight,
                editable = editable,
                hasThreshold = uiState.trackingType.hasPbThreshold,
                onOpen = { actions.onOptionOpen(it.id) },
                onRemove = { actions.onOptionRemove(it.id) },
                onArchive = { actions.onOptionArchive(it.id) },
            )
        }
        if (editable) TextButton(onClick = onAdd) { Text(stringResource(R.string.equipment_add)) }
    }
}

@Composable
private fun EditorOptionRow(
    option: EditorOption,
    showConvention: Boolean,
    editable: Boolean,
    hasThreshold: Boolean,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    onArchive: () -> Unit,
) {
    val label =
        option.qualifier?.let { stringResource(R.string.exercise_option_label, option.equipment, it) }
            ?: option.equipment
    // Without a threshold and a convention that can change, there is nothing to choose.
    val chooses = hasThreshold || (showConvention && !option.locked)
    val details =
        if (editable && chooses) {
            Modifier.clickable(role = Role.Button, onClick = onOpen)
        } else {
            Modifier.semantics(mergeDescendants = true) {}
        }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier
                .weight(1f)
                .then(details)
                .heightIn(min = 48.dp)
                .padding(vertical = 4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (showConvention) {
                Text(
                    text = stringResource(option.convention.labelResourceId),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (option.locked) {
                Text(
                    text = stringResource(R.string.exercise_option_in_use),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (option.fullName.isNotEmpty()) {
                Text(
                    text = option.fullName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (option.locked && showConvention) LockPill(R.string.exercise_convention_locked_reason)
        if (editable) {
            DenzIconButton(
                icon = DenzIcons.Archived.drawable,
                label = stringResource(R.string.item_archive, label),
                onClick = onArchive,
            )
            if (!option.locked) RemoveButton(label, onRemove)
        }
    }
}

/** For a type without weight there is one option at most, so those that are there cannot be picked again. */
@Composable
internal fun EquipmentPicker(
    uiState: ExerciseEditorUiState,
    onChoose: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val taken =
        if (uiState.trackingType.recordsWeight) emptySet() else uiState.options.map { it.equipmentId }.toSet()
    val alreadyChosen = stringResource(R.string.exercise_already_chosen)
    SearchPickerSheet(
        title = stringResource(R.string.exercise_equipment_picker_title),
        searchLabel = stringResource(R.string.exercise_equipment_search),
        options =
            uiState.equipmentChoices.map {
                val chosen = it.id in taken
                PickerOption(it, enabled = !chosen, supportingText = alreadyChosen.takeIf { chosen })
            },
        onChoose = {
            onDismiss()
            onChoose(it)
        },
        onDismiss = onDismiss,
    )
}
