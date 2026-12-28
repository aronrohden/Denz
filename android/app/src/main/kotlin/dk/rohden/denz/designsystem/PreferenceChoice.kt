package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R

@Composable
fun <T> PreferenceChoice(
    title: String,
    selected: T,
    choices: List<PreferenceChoiceOption<T>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    stackWhenNarrow: Boolean = false,
) {
    val fontScale = LocalDensity.current.fontScale
    val selectedLabel = choices.first { it.value == selected }.label
    var showChoices by remember { mutableStateOf(false) }
    BoxWithConstraints(modifier) {
        val availableWidth = maxWidth
        val showRadioChoices = stackWhenNarrow && availableWidth < segmentedWidth(choices)
        Column(Modifier.fillMaxWidth()) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(bottom = 4.dp),
            )
            when {
                showRadioChoices -> {
                    RadioPreferenceChoices(title, selected, choices, onSelect, showSupportingText = true)
                }

                !stackWhenNarrow && availableWidth < 260.dp * fontScale -> {
                    CompactPreferenceChoice(title, selectedLabel) { showChoices = true }
                }

                else -> {
                    SegmentedPreferenceChoice(title, selected, choices, onSelect)
                }
            }
            if (!showRadioChoices) {
                choices.first { it.value == selected }.supportingText?.let { supportingText ->
                    Text(
                        text = supportingText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    if (showChoices) {
        PreferenceChoiceSheet(title, selected, choices, onSelect) { showChoices = false }
    }
}

@Composable
private fun segmentedWidth(choices: List<PreferenceChoiceOption<*>>): Dp {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val textMeasurer = rememberTextMeasurer()
    val textStyle = MaterialTheme.typography.labelLarge
    val widestLabel = choices.maxOf { textMeasurer.measure(it.label, textStyle, maxLines = 1).size.width }
    val padding = SegmentedButtonDefaults.ContentPadding
    // Each segment is equally wide and reserves space for the selection icon.
    val segmentWidth =
        with(density) {
            val labelAndIcon = widestLabel + SegmentedButtonDefaults.IconSize.roundToPx() + 8.dp.roundToPx()
            val horizontalPadding =
                padding.calculateStartPadding(layoutDirection).roundToPx() +
                    padding.calculateEndPadding(layoutDirection).roundToPx()
            maxOf(ButtonDefaults.MinWidth.roundToPx(), labelAndIcon + horizontalPadding)
        }
    return with(density) {
        (segmentWidth * choices.size - SegmentedButtonDefaults.BorderWidth.roundToPx() * (choices.size - 1)).toDp()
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
    KeepListItem()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            text = stringResource(R.string.unit_choice_sheet_title, title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
        )
        RadioPreferenceChoices(
            title = title,
            selected = selected,
            choices = choices,
            onSelect = {
                onSelect(it)
                onDismiss()
            },
            horizontalPadding = 24.dp,
            showSupportingText = true,
        )
    }
}

@Composable
private fun <T> RadioPreferenceChoices(
    title: String,
    selected: T,
    choices: List<PreferenceChoiceOption<T>>,
    onSelect: (T) -> Unit,
    horizontalPadding: Dp = 0.dp,
    showSupportingText: Boolean = false,
) {
    Column(Modifier.selectableGroup()) {
        choices.forEach { choice ->
            val description =
                if (showSupportingText && choice.supportingText != null) {
                    stringResource(
                        R.string.preference_choice_accessibility_description_with_supporting,
                        title,
                        choice.label,
                        choice.supportingText,
                    )
                } else {
                    stringResource(R.string.preference_choice_accessibility_description, title, choice.label)
                }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = choice.value == selected,
                            role = Role.RadioButton,
                            onClick = { onSelect(choice.value) },
                        ).padding(horizontal = horizontalPadding, vertical = 12.dp)
                        .semantics { contentDescription = description },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = choice.value == selected, onClick = null)
                Column(Modifier.padding(start = 16.dp)) {
                    Text(choice.label)
                    if (showSupportingText) {
                        choice.supportingText?.let { supportingText ->
                            Text(
                                text = supportingText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
