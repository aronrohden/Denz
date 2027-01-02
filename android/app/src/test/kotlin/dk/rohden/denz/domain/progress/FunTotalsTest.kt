package dk.rohden.denz.domain.progress

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.comparison.ComparisonKind
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Volume
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

// A Sunday.
private val TODAY = LocalDate.parse("2027-01-10")

class FunTotalsTest {
    private fun workout(
        date: String,
        vararg sets: CompletedSet,
    ) = WorkoutAggregate.of(date, java.time.Instant.parse("${date}T12:00:00Z"), "UTC", sets.toList())

    private fun lifted(kilograms: Double) =
        CompletedSet(
            "press",
            null,
            TrackingType.Known.REPS_WEIGHT,
            WeightConvention.Known.TOTAL_INCL_BAR,
            SetKind.Known.WORKING,
            SetValues(10, kilograms),
        )

    private fun ran(metres: Double) =
        CompletedSet(
            "run",
            null,
            TrackingType.Known.DISTANCE,
            WeightConvention.Known.TOTAL_INCL_BAR,
            SetKind.Known.WORKING,
            SetValues(distanceM = metres),
        )

    private val pulls =
        CompletedSet(
            "pull",
            null,
            TrackingType.Known.REPS_WEIGHT,
            WeightConvention.Known.BODYWEIGHT,
            SetKind.Known.WORKING,
            SetValues(45),
        )

    private val history =
        listOf(
            workout("2027-01-08", lifted(100.0), pulls),
            workout("2027-01-03", lifted(50.0), ran(5_000.0)),
            workout("2026-12-31", lifted(20.0)),
        )

    private fun totals(
        firstDay: DayOfWeek = DayOfWeek.MONDAY,
        bodyweight: Double? = null,
    ) = FunTotals.of(history, TODAY, firstDay) { bodyweight }

    @Test
    fun theWeekTheMonthAndAllTimeEachAddUpTheirWorkouts() {
        val totals = totals()

        assertThat(totals.week.volume).isEqualTo(Volume(1_000.0, 45))
        assertThat(totals.week.distanceM).isEqualTo(0.0)
        assertThat(totals.month.volume).isEqualTo(Volume(1_500.0, 45))
        assertThat(totals.month.distanceM).isEqualTo(5_000.0)
        assertThat(totals.allTime.volume).isEqualTo(Volume(1_700.0, 45))
        assertThat(totals.week.start).isEqualTo(LocalDate.parse("2027-01-04"))
        assertThat(totals.hasDistance).isTrue()
    }

    @Test
    fun theWeekStartsAsTheRegionSaysAndAKnownBodyweightCountsTheReps() {
        assertThat(totals(DayOfWeek.SUNDAY).week.volume.kilograms).isEqualTo(0.0)
        assertThat(totals(bodyweight = 80.0).week.volume).isEqualTo(Volume(4_600.0))
    }

    @Test
    fun withoutAnyDistanceThereIsNone() {
        assertThat(FunTotals.of(history.take(1), TODAY, DayOfWeek.MONDAY) { null }.hasDistance).isFalse()
    }

    @Test
    fun aComparisonStaysUntilItsTotalChanges() {
        val week = PeriodTotal(FunPeriod.WEEK, LocalDate.parse("2027-01-04"), Volume(19_200.0))

        assertThat(week.comparison(ComparisonKind.MASS)).isNotNull()
        assertThat(week.copy().comparison(ComparisonKind.MASS)).isEqualTo(week.comparison(ComparisonKind.MASS))
        assertThat(week.comparison(ComparisonKind.DISTANCE)).isNull()
    }
}
