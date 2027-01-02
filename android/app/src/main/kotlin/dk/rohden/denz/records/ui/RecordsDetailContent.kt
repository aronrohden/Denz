package dk.rohden.denz.records.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.records.CurrentRecords
import dk.rohden.denz.domain.records.RecordEvent
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.units.UnitDefaults

private const val MAX_LISTED_WEIGHTS = 20

@Immutable
data class ShownRecord(
    val type: RecordType,
    val value: RecordValue,
    val achievedAtMillis: Long,
)

/** The records of the exercise and option of a set. */
@Immutable
data class ShownRecords(
    val convention: WeightConvention,
    /** Null while no set qualifies for the main record of the tracking type. */
    val main: ShownRecord?,
    val all: List<ShownRecord>,
)

/** Null when there is no record. */
fun shownRecords(records: CurrentRecords): ShownRecords? {
    val setup = records.setup ?: return null
    val all = records.listed(setup.convention).map { it.shown() }
    return ShownRecords(setup.convention, records.main?.shown(), all).takeIf { all.isNotEmpty() }
}

/** Every record, with most reps at a weight for the hardest weights only. */
private fun CurrentRecords.listed(convention: WeightConvention): List<RecordEvent> {
    // Heaviest first, and the hardest with assistance is the one with the least of it.
    val weights = all.filter { it.type == RecordType.REPS_AT_WEIGHT }
    val dropped =
        if (convention == WeightConvention.Known.ASSISTED) {
            weights.dropLast(MAX_LISTED_WEIGHTS)
        } else {
            weights.drop(MAX_LISTED_WEIGHTS)
        }
    return all - dropped.toSet()
}

fun RecordEvent.shown() = ShownRecord(type, value, source.startedAt.toEpochMilli())

/** The records a set beat when it was done, if any, and then every record there is. */
@Composable
fun RecordsDetailContent(
    records: ShownRecords,
    units: UnitDefaults,
    modifier: Modifier = Modifier,
    beaten: List<ShownRecord> = emptyList(),
) {
    Column(modifier) {
        if (beaten.isNotEmpty()) {
            Heading(R.string.record_new_in_this_set)
            beaten.forEach { Line(recordNamedText(it, records.convention, units)) }
            Heading(R.string.record_all)
        }
        records.all.forEach { Line(recordLineText(it, records.convention, units)) }
    }
}

@Composable
private fun Heading(
    @StringRes text: Int,
) = Text(
    text = stringResource(text),
    style = MaterialTheme.typography.titleSmall,
    modifier = Modifier.padding(top = 8.dp).semantics { heading() },
)

@Composable
private fun Line(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium)
