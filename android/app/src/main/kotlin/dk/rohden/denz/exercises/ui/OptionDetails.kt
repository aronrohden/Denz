package dk.rohden.denz.exercises.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzBottomSheet
import dk.rohden.denz.designsystem.DenzDecimalField
import dk.rohden.denz.designsystem.ExplainedOption
import dk.rohden.denz.designsystem.ExplainedOptions
import dk.rohden.denz.designsystem.IntStepper
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.labelResourceId
import dk.rohden.denz.domain.exercise.PB_DISTANCE_FRACTION_DIGITS
import dk.rohden.denz.domain.exercise.PB_MIN_REPS
import dk.rohden.denz.domain.exercise.PbThreshold
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.pbDistanceEntryText
import dk.rohden.denz.domain.exercise.pbDistanceRange
import dk.rohden.denz.domain.format.MAX_DECIMAL_INPUT_LENGTH

/** The details of one option: how its weight is entered, and what counts towards a personal record. */
@Composable
internal fun OptionDetails(
    sheet: OptionSheet,
    actions: ExerciseEditorActions,
) {
    DenzBottomSheet(actions.onOptionClose) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Text(
                text = sheet.equipment,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp).semantics { heading() },
            )
            if (sheet.showConvention) Convention(sheet, actions.onConventionChoose)
            sheet.threshold?.let { Threshold(sheet, it, actions) }
        }
    }
}

@Composable
private fun Convention(
    sheet: OptionSheet,
    onChoose: (WeightConvention.Known) -> Unit,
) {
    if (sheet.conventionLocked) {
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
            Text(text = stringResource(sheet.selected.labelResourceId), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = stringResource(R.string.exercise_convention_locked_reason),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    if (sheet.duplicate) Refusal(stringResource(R.string.exercise_option_exists))
    if (sheet.archivedDuplicate) Refusal(stringResource(R.string.exercise_option_archived_exists))
    ExplainedOptions(
        options =
            WeightConvention.Known.entries.map {
                ExplainedOption(
                    label = stringResource(it.labelResourceId),
                    explanation = stringResource(it.explanationResourceId),
                )
            },
        selectedIndex = WeightConvention.Known.entries.indexOf(sheet.selected),
        onSelect = { onChoose(WeightConvention.Known.entries[it]) },
    )
}

@Composable
private fun Refusal(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        modifier =
            Modifier
                .padding(horizontal = 24.dp, vertical = 4.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun Threshold(
    sheet: OptionSheet,
    threshold: PbThreshold,
    actions: ExerciseEditorActions,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
        Text(
            text = stringResource(R.string.pb_threshold_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        when (threshold) {
            is PbThreshold.MinReps -> MinRepsThreshold(threshold, actions.onPbMinRepsChange)
            is PbThreshold.MinDistance -> MinDistanceThreshold(sheet, threshold, actions)
        }
    }
}

@Composable
private fun MinRepsThreshold(
    threshold: PbThreshold.MinReps,
    onChange: (Int?) -> Unit,
) {
    val text = if (threshold.followsDefault) R.plurals.pb_reps_default else R.plurals.pb_reps
    Column {
        IntStepper(
            label = stringResource(R.string.pb_min_reps),
            value = threshold.reps,
            min = PB_MIN_REPS.first,
            max = PB_MIN_REPS.last,
            valueText = pluralStringResource(text, threshold.reps, threshold.reps),
            onValueChange = onChange,
            modifier = Modifier.fillMaxWidth(),
        )
        UseDefault(enabled = !threshold.followsDefault) { onChange(null) }
    }
}

@Composable
private fun MinDistanceThreshold(
    sheet: OptionSheet,
    threshold: PbThreshold.MinDistance,
    actions: ExerciseEditorActions,
) {
    val locale = LocalRegionalSettings.current.locale
    val unit = sheet.distanceUnit
    val unitLabel = stringResource(unit.labelResourceId)
    val stored = threshold.metres?.let { pbDistanceEntryText(it, locale, unit) }.orEmpty()
    var text by rememberSaveable(sheet.optionId, unit, locale) { mutableStateOf(stored) }
    Column {
        Text(
            text =
                threshold.metres?.let {
                    stringResource(
                        R.string.pb_distance_value,
                        unit.format(it, locale, PB_DISTANCE_FRACTION_DIGITS),
                        unitLabel,
                    )
                } ?: stringResource(R.string.pb_any_distance_default),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        DenzDecimalField(
            text = text,
            onTextChange = {
                val input = it.take(MAX_DECIMAL_INPUT_LENGTH + 1)
                if (input != text) {
                    text = input
                    actions.onPbDistanceChange(input, locale)
                }
            },
            onValueCommit = {},
            label = stringResource(R.string.pb_min_distance),
            locale = locale,
            range = pbDistanceRange(),
            maxFractionDigits = PB_DISTANCE_FRACTION_DIGITS,
            modifier = Modifier.fillMaxWidth(),
            suffix = unitLabel,
            emptyText = stringResource(R.string.pb_any_distance),
        )
        UseDefault(enabled = threshold.metres != null) {
            text = ""
            actions.onPbDistanceClear()
        }
    }
}

@Composable
private fun UseDefault(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    TextButton(onClick = onClick, enabled = enabled) { Text(stringResource(R.string.pb_use_default)) }
}
