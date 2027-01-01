package dk.rohden.denz.summary.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.records.ui.Celebration
import dk.rohden.denz.records.ui.PbBadge
import dk.rohden.denz.records.ui.UpdatingRecordsPill
import dk.rohden.denz.records.ui.celebrationScale
import dk.rohden.denz.records.ui.recordChangeText
import dk.rohden.denz.records.ui.spokenRecordChange

/** "3 new PBs", which heads the entries. */
@Composable
internal fun VictoryHeader(
    count: Int,
    updatingRecords: Int?,
    celebration: Celebration,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = pluralStringResource(R.plurals.summary_new_pbs, count, count),
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.celebrationScale(celebration).semantics { heading() },
        )
        updatingRecords?.let { UpdatingRecordsPill(it) }
    }
}

/** One exercise and option with its new records, read as one. */
@Composable
internal fun VictoryEntry(
    victory: SummaryVictory,
    units: UnitDefaults,
    celebration: Celebration,
) {
    val name = victory.name ?: stringResource(R.string.workout_exercise_missing)
    val spokenName = stringResource(R.string.summary_new_record_of, name)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) {}
                .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // The words of the entry say what the badge shows.
        PbBadge(
            type =
                victory.records
                    .first()
                    .record.type,
            convention = victory.convention,
            celebration = celebration,
            modifier = Modifier.clearAndSetSemantics {},
        )
        Text(
            text = name,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { contentDescription = spokenName },
        )
        victory.records.forEach { new ->
            val spoken = spokenRecordChange(new.record, new.previous, victory.convention, units)
            Text(
                text = recordChangeText(new.record, new.previous, victory.convention, units),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.semantics { contentDescription = spoken },
            )
        }
    }
}
