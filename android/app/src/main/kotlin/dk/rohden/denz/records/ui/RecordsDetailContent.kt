package dk.rohden.denz.records.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.records.CurrentRecords
import dk.rohden.denz.domain.records.RecordEvent
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.units.UnitDefaults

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
    val all = records.all.map { it.shown() }
    return ShownRecords(setup.convention, records.main?.shown(), all).takeIf { all.isNotEmpty() }
}

private fun RecordEvent.shown() = ShownRecord(type, value, source.startedAt.toEpochMilli())

@Composable
fun RecordsDetailContent(
    records: ShownRecords,
    units: UnitDefaults,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        records.all.forEach {
            Text(recordLineText(it, records.convention, units), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
