package dk.rohden.denz.records.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val START = "New personal record, "

/** What a screen reader is told about a new record of each kind, with the units in full. */
@RunWith(RobolectricTestRunner::class)
class RecordAnnouncementTest {
    @get:Rule
    val rule = createComposeRule()

    private val cases =
        listOf(
            Triple(
                RecordType.HEAVIEST to RecordValue(weightKg = 15.0, reps = 5),
                WeightConvention.Known.WEIGHTED,
                "heaviest, plus 15 kilograms times 5",
            ),
            Triple(
                RecordType.MOST_REPS to RecordValue(reps = 25),
                WeightConvention.Known.BODYWEIGHT,
                "most reps, 25 reps",
            ),
            Triple(
                RecordType.LONGEST_DURATION to RecordValue(durationSeconds = 130.0),
                WeightConvention.Known.TOTAL_INCL_BAR,
                "longest, 2 minutes 10 seconds",
            ),
            Triple(
                RecordType.LONGEST_DISTANCE to RecordValue(distanceM = 850.0),
                WeightConvention.Known.TOTAL_INCL_BAR,
                "longest, 850 metres",
            ),
            Triple(
                RecordType.FASTEST_PACE to RecordValue(durationSeconds = 1_500.0, distanceM = 5_000.0),
                WeightConvention.Known.TOTAL_INCL_BAR,
                "fastest pace, 5 minutes per kilometre",
            ),
            Triple(
                RecordType.HEAVIEST_AT_DISTANCE to RecordValue(weightKg = 32.0, distanceM = 30.0),
                WeightConvention.Known.PER_HAND,
                "heaviest, 32 kilograms per hand over 30 metres",
            ),
        )

    @Test
    fun everyKindOfRecordIsSpokenWithItsUnitsInFull() {
        rule.setContent {
            ProvideRegionalSettings {
                Column {
                    cases.forEach { (record, convention, _) ->
                        val shown = ShownRecord(record.first, record.second, 0)
                        Text(recordAnnouncement(shown, convention, UnitDefaults(WeightUnit.KG, DistanceUnit.KM)))
                    }
                }
            }
        }

        cases.forEach { (_, _, spoken) -> rule.onNodeWithText(START + spoken).assertExists() }
    }
}
