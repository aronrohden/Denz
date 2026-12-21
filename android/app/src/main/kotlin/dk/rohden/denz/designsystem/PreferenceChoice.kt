package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R

@Composable
fun <T> PreferenceChoice(
    title: String,
    selected: T,
    choices: List<PreferenceChoiceOption<T>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val fontScale = LocalDensity.current.fontScale
    val selectedLabel = choices.first { it.value == selected }.label
    var showChoices by remember { mutableStateOf(false) }
    BoxWithConstraints(modifier) {
        val availableWidth = maxWidth
        Column(Modifier.fillMaxWidth()) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            if (availableWidth < 260.dp * fontScale) {
                CompactPreferenceChoice(title, selectedLabel) { showChoices = true }
            } else {
                SegmentedPreferenceChoice(title, selected, choices, onSelect)
            }
        }
    }

    if (showChoices) {
        PreferenceChoiceSheet(title, selected, choices, onSelect) { showChoices = false }
    }
}

@Composable
private fun CompactPreferenceChoice(
    title: String,
    selectedLabel: String,
    onClick: () -> Unit,
) {
    val changeLabel = stringResource(R.string.unit_choice_change)
    val buttonText = stringResource(R.string.choice_value_change, selectedLabel, changeLabel)
    val description =
        stringResource(
            R.string.preference_choice_change_accessibility_description,
            title,
            selectedLabel,
            changeLabel,
        )
    TextButton(
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = description },
    ) {
        Text(buttonText)
    }
}

@Composable
private fun <T> SegmentedPreferenceChoice(
    title: String,
    selected: T,
    choices: List<PreferenceChoiceOption<T>>,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SingleChoiceSegmentedButtonRow {
            choices.forEachIndexed { index, choice ->
                val description =
                    stringResource(
                        R.string.preference_choice_accessibility_description,
                        title,
                        choice.label,
                    )
                SegmentedButton(
                    selected = choice.value == selected,
                    onClick = { onSelect(choice.value) },
                    shape = SegmentedButtonDefaults.itemShape(index, choices.size),
                    modifier = Modifier.semantics { contentDescription = description },
                ) {
                    Text(choice.label)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> PreferenceChoiceSheet(
    title: String,
    selected: T,
    choices: List<PreferenceChoiceOption<T>>,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            text = stringResource(R.string.unit_choice_sheet_title, title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
        )
        Column(Modifier.selectableGroup()) {
            choices.forEach { choice ->
                val description =
                    stringResource(
                        R.string.preference_choice_accessibility_description,
                        title,
                        choice.label,
                    )
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = choice.value == selected,
                                onClick = {
                                    onSelect(choice.value)
                                    onDismiss()
                                },
                            ).padding(horizontal = 24.dp, vertical = 12.dp)
                            .semantics { contentDescription = description },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = choice.value == selected, onClick = null)
                    Text(choice.label, modifier = Modifier.padding(start = 16.dp))
                }
            }
        }
    }
}
