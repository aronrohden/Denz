package dk.rohden.denz.designsystem

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit

private val NarrowChoiceWidth = 360.dp
private const val LARGE_FONT_SCALE = 1.8f

@Composable
fun WeightUnitChoice(
    title: String,
    selectedUnit: WeightUnit,
    onSelect: (WeightUnit) -> Unit,
    modifier: Modifier = Modifier,
) {
    UnitChoice(
        title = title,
        selectedUnit = selectedUnit,
        choices = WeightUnit.entries,
        label = { it.labelResource() },
        sheetTitle = stringResource(R.string.unit_choice_sheet_title, title),
        onSelect = onSelect,
        modifier = modifier,
    )
}

@Composable
fun DistanceUnitChoice(
    title: String,
    selectedUnit: DistanceUnit,
    onSelect: (DistanceUnit) -> Unit,
    modifier: Modifier = Modifier,
) {
    UnitChoice(
        title = title,
        selectedUnit = selectedUnit,
        choices = DistanceUnit.entries,
        label = { it.labelResource() },
        sheetTitle = stringResource(R.string.unit_choice_sheet_title, title),
        onSelect = onSelect,
        modifier = modifier,
    )
}

@Composable
private fun <T> UnitChoice(
    title: String,
    selectedUnit: T,
    choices: List<T>,
    label: @Composable (T) -> String,
    sheetTitle: String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showChoices by remember { mutableStateOf(false) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val useRadioSheet =
            maxWidth < NarrowChoiceWidth ||
                LocalDensity.current.fontScale >= LARGE_FONT_SCALE
        if (useRadioSheet) {
            val selectedDescription =
                stringResource(R.string.unit_choice_accessibility_description, title, label(selectedUnit))
            UnitChoiceSummary(
                title = title,
                selectedLabel = label(selectedUnit),
                selectedDescription = selectedDescription,
                onChange = { showChoices = true },
            )
        } else {
            SegmentedUnitChoices(
                title = title,
                selectedUnit = selectedUnit,
                choices = choices,
                label = label,
                onSelect = onSelect,
            )
        }
    }

    if (showChoices) {
        UnitChoiceSheet(
            title = title,
            sheetTitle = sheetTitle,
            selectedUnit = selectedUnit,
            choices = choices,
            label = label,
            onDismissRequest = { showChoices = false },
            onSelect = {
                showChoices = false
                onSelect(it)
            },
        )
    }
}

@Composable
private fun UnitChoiceSummary(
    title: String,
    selectedLabel: String,
    selectedDescription: String,
    onChange: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(selectedLabel, style = MaterialTheme.typography.bodyLarge)
        }
        TextButton(
            onClick = onChange,
            modifier =
                Modifier.semantics {
                    contentDescription = selectedDescription
                },
        ) {
            Text(stringResource(R.string.unit_choice_change))
        }
    }
}

@Composable
private fun <T> SegmentedUnitChoices(
    title: String,
    selectedUnit: T,
    choices: List<T>,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.selectableGroup()) {
            choices.forEachIndexed { index, choice ->
                val choiceLabel = label(choice)
                val choiceDescription =
                    stringResource(R.string.unit_choice_accessibility_description, title, choiceLabel)
                SegmentedButton(
                    selected = choice == selectedUnit,
                    onClick = { onSelect(choice) },
                    shape = SegmentedButtonDefaults.itemShape(index, choices.size),
                    modifier =
                        Modifier.semantics {
                            contentDescription = choiceDescription
                            selected = choice == selectedUnit
                        },
                ) {
                    Text(choiceLabel)
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun <T> UnitChoiceSheet(
    title: String,
    sheetTitle: String,
    selectedUnit: T,
    choices: List<T>,
    label: @Composable (T) -> String,
    onDismissRequest: () -> Unit,
    onSelect: (T) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismissRequest) {
        Text(
            text = sheetTitle,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp),
        ) {
            choices.forEach { choice ->
                val choiceLabel = label(choice)
                val choiceDescription =
                    stringResource(R.string.unit_choice_accessibility_description, title, choiceLabel)
                val selected = choice == selectedUnit
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = { onSelect(choice) },
                            ).padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selected, onClick = null)
                    Text(
                        text = choiceLabel,
                        modifier =
                            Modifier
                                .weight(1f)
                                .padding(start = 16.dp)
                                .semantics { contentDescription = choiceDescription },
                    )
                }
            }
        }
    }
}

@Composable
private fun WeightUnit.labelResource(): String = stringResource(labelResourceId)

@get:StringRes
val WeightUnit.labelResourceId: Int
    get() =
        when (this) {
            WeightUnit.KG -> R.string.unit_kg
            WeightUnit.LB -> R.string.unit_lb
        }

@Composable
private fun DistanceUnit.labelResource(): String = stringResource(labelResourceId)

@get:StringRes
val DistanceUnit.labelResourceId: Int
    get() =
        when (this) {
            DistanceUnit.KM -> R.string.unit_km
            DistanceUnit.MI -> R.string.unit_mi
        }
