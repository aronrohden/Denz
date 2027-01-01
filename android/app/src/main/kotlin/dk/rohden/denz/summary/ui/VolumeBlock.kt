package dk.rohden.denz.summary.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.distanceText
import dk.rohden.denz.designsystem.volumeText
import dk.rohden.denz.domain.comparison.Comparison
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.records.ui.comparisonText

// A total converted to pounds reads whole, as its decimals were never entered.
private const val POUND_DIGITS = 0
private const val KILOGRAM_DIGITS = 2
private const val KILOMETRE_DIGITS = 3
private const val MILE_DIGITS = 2

/** What was lifted and how far it went, each with what it compares to. */
@Composable
internal fun VolumeBlock(state: SummaryUiState) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.volume?.let {
            val digits = if (state.units.weightUnit == WeightUnit.LB) POUND_DIGITS else KILOGRAM_DIGITS
            Total(volumeText(it, state.units, digits), state.volumeComparison)
        }
        state.distanceM?.let {
            val unit = state.units.distanceUnit
            val digits = if (unit == DistanceUnit.MI) MILE_DIGITS else KILOMETRE_DIGITS
            Total(
                stringResource(R.string.summary_distance, distanceText(it, unit, digits)),
                state.distanceComparison,
            )
        }
    }
}

@Composable
private fun Total(
    text: String,
    comparison: Comparison?,
) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text(text, style = MaterialTheme.typography.headlineSmall)
        comparison?.let { Text(comparisonText(it), style = MaterialTheme.typography.bodyLarge) }
    }
}
