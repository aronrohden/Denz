package dk.rohden.denz.summary.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProgressStrip
import dk.rohden.denz.domain.workout.ExerciseStatus

private const val MINUTES_PER_HOUR = 60

@Composable
internal fun StatsBlock(stats: SessionStats) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            stats.durationMinutes?.let {
                Stat(
                    R.string.summary_duration,
                    stringResource(R.string.summary_duration_value, it / MINUTES_PER_HOUR, it % MINUTES_PER_HOUR),
                )
            }
            Stat(
                R.string.summary_exercises,
                stringResource(R.string.summary_of_total, stats.exercisesDone, stats.statuses.size),
            )
            Stat(R.string.summary_sets, stringResource(R.string.summary_of_total, stats.setsDone, stats.sets))
        }
        if (stats.statuses.isNotEmpty()) {
            ProgressStrip(
                statuses = stats.statuses,
                description =
                    pluralStringResource(
                        R.plurals.summary_strip,
                        stats.statuses.size,
                        stats.exercisesDone,
                        stats.statuses.size,
                        stats.statuses.count { it == ExerciseStatus.SKIPPED },
                    ),
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
    }
}

@Composable
private fun Stat(
    label: Int,
    value: String,
) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
        Text(value, style = MaterialTheme.typography.headlineSmall)
    }
}
