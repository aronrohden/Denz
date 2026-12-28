package dk.rohden.denz.programs.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.cooldownText

/** The block of a default program as it is planned, with nothing to change. */
internal fun LazyListScope.previewItems(
    uiState: BlockEditorUiState,
    conventionLabel: @Composable (WeightConvention) -> String,
    modifier: Modifier,
) {
    uiState.options.firstOrNull { it.selected }?.let { option ->
        item(key = "option") { PreviewText(optionLabel(option, conventionLabel), modifier) }
    }
    if (uiState.notes.isNotBlank()) {
        item(key = "notes") { PreviewText(uiState.notes, modifier) }
    }
    if (uiState.warmups.isNotEmpty()) {
        item(key = "warmups") { SectionHeading(R.string.program_warmup_sets, modifier) }
        items(uiState.warmups, key = { it.setId.orEmpty() }) { PreviewSetRow(uiState, it, modifier) }
    }
    item(key = "working") { SectionHeading(R.string.program_working_sets, modifier) }
    val shared = uiState.shared
    if (shared != null) {
        item(key = "count") {
            val sets = stringResource(R.string.program_sets)
            PreviewText(stringResource(R.string.program_preview_value, sets, uiState.setCount.toString()), modifier)
        }
        item(key = "shared") { PreviewSetRow(uiState, shared, modifier) }
    } else {
        items(uiState.working, key = { it.setId.orEmpty() }) { PreviewSetRow(uiState, it, modifier) }
    }
    unknownSetItems(uiState, modifier)
}

/** The sets of a kind from another app version, shown and left alone. */
internal fun LazyListScope.unknownSetItems(
    uiState: BlockEditorUiState,
    modifier: Modifier,
) {
    if (uiState.unknown.isEmpty()) return
    item(key = "unknown") {
        Text(
            text = pluralStringResource(R.plurals.program_unknown_sets, uiState.unknown.size, uiState.unknown.size),
            style = MaterialTheme.typography.bodyMedium,
            modifier = modifier.padding(vertical = 8.dp),
        )
    }
    items(uiState.unknown, key = { it.setId.orEmpty() }) { PreviewSetRow(uiState, it, modifier) }
}

@Composable
private fun PreviewText(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(text = text, style = MaterialTheme.typography.bodyLarge, modifier = modifier.padding(vertical = 4.dp))
}

@Composable
internal fun optionLabel(
    option: OptionItem,
    conventionLabel: @Composable (WeightConvention) -> String,
): String {
    val convention = option.convention?.let { conventionLabel(it) }
    return convention?.let { stringResource(R.string.program_joined, option.equipment, it) } ?: option.equipment
}

/** The targets and cooldown of a set as they are planned. */
@Composable
internal fun PreviewSetRow(
    uiState: BlockEditorUiState,
    row: SetRowItem,
    modifier: Modifier = Modifier,
) {
    Column(modifier.testTag(setRowTag(row.setId)).padding(vertical = 8.dp)) {
        setTitle(row)?.let {
            Text(text = it, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        }
        val targets = row.targets.filter { it.text.isNotEmpty() }.map { targetLabel(it.field, uiState) to it.text }
        val cooldown = stringResource(R.string.exercise_cooldown) to cooldownText(row.cooldownSeconds)
        (targets + cooldown).forEach { (label, value) ->
            Text(
                text = stringResource(R.string.program_preview_value, label, value),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}
