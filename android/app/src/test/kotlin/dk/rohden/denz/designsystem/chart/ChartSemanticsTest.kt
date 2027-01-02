package dk.rohden.denz.designsystem.chart

import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.progress.TrendSummary
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.ValueKind
import dk.rohden.denz.domain.units.WeightUnit
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.util.Locale

private val METRIC = UnitDefaults(WeightUnit.KG, DistanceUnit.KM)
private val IMPERIAL = UnitDefaults(WeightUnit.LB, DistanceUnit.MI)
private val DANISH = Locale.forLanguageTag("da-DK")

@RunWith(RobolectricTestRunner::class)
class ChartSemanticsTest {
    private val rise = TrendSummary(14, 80.0, 92.5, 92.5, 80.0, 2, null)

    private fun describe(
        summary: TrendSummary,
        kind: ValueKind,
        units: UnitDefaults = METRIC,
        locale: Locale = Locale.US,
    ) = RuntimeEnvironment
        .getApplication()
        .resources
        .chartDescription("Estimated 1RM", "last 6 months", summary, kind, units, locale)

    @Test
    fun theTrendIsSaidInOneSentence() {
        assertThat(describe(rise, ValueKind.ESTIMATED_WEIGHT)).isEqualTo(
            "Estimated 1RM, last 6 months, 14 workouts: from 80 to 92.5 kilograms, highest 92.5, lowest 80, " +
                "2 personal records",
        )
    }

    @Test
    fun numbersFollowTheRegionAndUnit() {
        assertThat(describe(rise, ValueKind.ESTIMATED_WEIGHT, locale = DANISH)).isEqualTo(
            "Estimated 1RM, last 6 months, 14 workouts: from 80 to 92,5 kilograms, highest 92,5, lowest 80, " +
                "2 personal records",
        )
        assertThat(describe(rise, ValueKind.ESTIMATED_WEIGHT, IMPERIAL)).isEqualTo(
            "Estimated 1RM, last 6 months, 14 workouts: from 176.4 to 203.9 pounds, highest 203.9, lowest 176.4, " +
                "2 personal records",
        )
    }

    @Test
    fun oneWorkoutWithoutRecordsLeavesThemOut() {
        val single = TrendSummary(1, 5000.0, 5000.0, 5000.0, 5000.0, 0, null)

        assertThat(describe(single, ValueKind.DISTANCE)).isEqualTo(
            "Estimated 1RM, last 6 months, 1 workout: from 5 to 5 kilometres, highest 5, lowest 5",
        )
        assertThat(describe(single, ValueKind.DISTANCE, IMPERIAL, DANISH)).isEqualTo(
            "Estimated 1RM, last 6 months, 1 workout: from 3,11 to 3,11 miles, highest 3,11, lowest 3,11",
        )
    }

    @Test
    fun durationsAndPacesAreSpokenInWords() {
        val times = TrendSummary(2, 60.0, 95.0, 95.0, 60.0, 1, null)
        val paces = TrendSummary(2, 0.36, 0.3, 0.36, 0.3, 0, null)

        assertThat(describe(times, ValueKind.DURATION)).isEqualTo(
            "Estimated 1RM, last 6 months, 2 workouts: from 1 minute to 1 minute 35 seconds, " +
                "highest 1 minute 35 seconds, lowest 1 minute, 1 personal record",
        )
        assertThat(describe(paces, ValueKind.PACE)).isEqualTo(
            "Estimated 1RM, last 6 months, 2 workouts: from 6 minutes to 5 minutes per kilometre, " +
                "highest 6 minutes, lowest 5 minutes",
        )
    }
}
