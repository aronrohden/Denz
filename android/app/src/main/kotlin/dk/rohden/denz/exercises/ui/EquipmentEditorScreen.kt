package dk.rohden.denz.exercises.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzDecimalField
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.labelResourceId
import dk.rohden.denz.domain.exercise.INCREMENT_FRACTION_DIGITS
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.incrementRange
import dk.rohden.denz.domain.format.MAX_DECIMAL_INPUT_LENGTH
import java.util.Locale

/** [onMissing] is called when the type to be edited does not exist. */
@Composable
fun EquipmentEditorRoute(
    viewModel: EquipmentEditorViewModel,
    onNavigateUp: () -> Unit,
    onMissing: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val leave by rememberUpdatedState(onMissing)
    LaunchedEffect(uiState.missing) { if (uiState.missing) leave() }
    EquipmentEditorScreen(
        uiState = uiState,
        onNameChange = viewModel::changeName,
        onConventionChange = viewModel::changeConvention,
        onIncrementChange = viewModel::changeIncrement,
        onShowInNameChange = viewModel::changeShowInName,
        onNavigateUp = onNavigateUp,
        modifier = modifier,
    )
}

@Composable
fun EquipmentEditorScreen(
    uiState: EquipmentEditorUiState,
    onNameChange: (String) -> Unit,
    onConventionChange: (WeightConvention.Known) -> Unit,
    onIncrementChange: (String, Locale) -> Unit,
    onShowInNameChange: (Boolean) -> Unit,
    onNavigateUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = if (uiState.isNew) R.string.equipment_new_title else R.string.equipment_title
    EditorScreen(stringResource(title), uiState.loaded && !uiState.missing, onNavigateUp, modifier) {
        NameField(
            storedName = uiState.name,
            isNew = uiState.isNew,
            error = uiState.nameError,
            duplicateArchivedError = R.string.equipment_error_duplicate_archived,
            onNameChange = onNameChange,
        )
        ConventionChoice(uiState.convention, onConventionChange)
        IncrementField(uiState, onIncrementChange)
        ShowInNameSwitch(uiState.showInName, onShowInNameChange)
        UsageText(uiState.usedBy)
    }
}

@Composable
private fun IncrementField(
    uiState: EquipmentEditorUiState,
    onIncrementChange: (String, Locale) -> Unit,
) {
    val locale = LocalRegionalSettings.current.locale
    val unit = uiState.weightUnit
    val shown =
        uiState.incrementText
            ?: uiState.incrementKg?.let { unit.format(it, locale, INCREMENT_FRACTION_DIGITS) }.orEmpty()
    // Typed text is shown at once; a changed unit shows the stored value converted.
    var text by rememberSaveable(unit, locale) { mutableStateOf(shown) }
    DenzDecimalField(
        text = text,
        onTextChange = {
            val input = it.take(MAX_DECIMAL_INPUT_LENGTH + 1)
            if (input != text) {
                text = input
                onIncrementChange(input, locale)
            }
        },
        onValueCommit = {},
        label = stringResource(R.string.equipment_increment),
        locale = locale,
        range = incrementRange(unit),
        maxFractionDigits = INCREMENT_FRACTION_DIGITS,
        modifier = Modifier.fillMaxWidth(),
        suffix = stringResource(unit.labelResourceId),
        emptyText = stringResource(R.string.equipment_increment_none),
    )
}

@Composable
private fun ShowInNameSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
                .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.equipment_show_in_name),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = null)
    }
}
