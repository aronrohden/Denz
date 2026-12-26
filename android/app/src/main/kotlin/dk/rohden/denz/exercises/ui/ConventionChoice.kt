package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ExplainedChoice
import dk.rohden.denz.designsystem.ExplainedOption
import dk.rohden.denz.domain.exercise.WeightConvention

/** The chosen weight-entry convention, with each convention explained in the choice. */
@Composable
internal fun ConventionChoice(
    selected: WeightConvention,
    onSelect: (WeightConvention.Known) -> Unit,
) {
    ExplainedChoice(
        title = stringResource(R.string.equipment_convention),
        selectedIndex = WeightConvention.Known.entries.indexOf(selected),
        selectedLabel = stringResource(selected.labelResourceId),
        options =
            WeightConvention.Known.entries.map {
                ExplainedOption(
                    label = stringResource(it.labelResourceId),
                    explanation = stringResource(it.explanationResourceId),
                )
            },
        onSelect = { onSelect(WeightConvention.Known.entries[it]) },
    )
}
