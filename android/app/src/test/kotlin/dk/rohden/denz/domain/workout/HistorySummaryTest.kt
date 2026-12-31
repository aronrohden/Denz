package dk.rohden.denz.domain.workout

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsOnly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import org.junit.Test

private fun performed(
    workoutId: String,
    reps: Int,
    kilograms: Double = 60.0,
    status: SetStatus = SetStatus.Known.COMPLETED,
) = PerformedSet(workoutId, status, SetValues(reps, kilograms))

/** Last result and First time, from the working sets of finished workouts, newest workout first. */
class HistorySummaryTest {
    private val skipped = SetStatus.Known.SKIPPED

    @Test
    fun theMostRecentWorkoutWins() {
        val summary =
            HistorySummary.of(
                List(3) { performed("thursday", 8, 62.5) } + List(3) { performed("monday", 8, 60.0) },
            )

        assertThat(summary.lastResult).containsExactly(*Array(3) { SetValues(8, 62.5) })
    }

    @Test
    fun aWorkoutWithOnlySkippedSetsIsPassedOver() {
        val summary =
            HistorySummary.of(listOf(performed("latest", 8, status = skipped), performed("before", 6)))

        assertThat(summary.lastResult).containsExactly(SetValues(6, 60.0))
    }

    @Test
    fun theLastWorkoutKeepsItsSkippedSetsButTheResultHasOnlyCompletedOnes() {
        val summary =
            HistorySummary.of(listOf(performed("a", 8), performed("a", 8, status = skipped), performed("b", 5)))

        assertThat(summary.lastWorkout.map { it.status })
            .containsExactly(SetStatus.Known.COMPLETED, SetStatus.Known.SKIPPED)
        assertThat(summary.lastResult).containsExactly(SetValues(8, 60.0))
    }

    @Test
    fun aSetBeyondLastTimeTakesTheLastOne() {
        val lastResult = listOf(SetValues(reps = 8), SetValues(reps = 6))

        assertThat(LastResultRule.at(lastResult, 0)).isEqualTo(SetValues(reps = 8))
        assertThat(LastResultRule.at(lastResult, 2)).isEqualTo(SetValues(reps = 6))
        assertThat(LastResultRule.at(emptyList(), 0)).isNull()
    }

    @Test
    fun valuesOutOfRangeCountForNothingButTheExerciseWasDone() {
        val hostile = HistorySummary.of(listOf(performed("synced", 5_000, 200.0)))
        val withOlder = HistorySummary.of(listOf(performed("synced", 5_000, 200.0), performed("older", 8)))

        assertThat(hostile.completed).isEmpty()
        assertThat(hostile.lastResult).isEmpty()
        assertThat(hostile.everDone).isTrue()
        assertThat(withOlder.completed).containsOnly(SetValues(8, 60.0))
        assertThat(withOlder.lastResult).containsExactly(SetValues(8, 60.0))
    }

    @Test
    fun aSetWithAnUnknownStatusIsNoCompletedSet() {
        val summary = HistorySummary.of(listOf(performed("a", 8, status = SetStatus.Unknown("later"))))

        assertThat(summary.completed).isEmpty()
        assertThat(summary.everDone).isFalse()
    }

    @Test
    fun firstTimeIsOnlyToldOnceTheHistoryIsLoaded() {
        assertThat(FirstTimeRule.applies(null)).isFalse()
        assertThat(FirstTimeRule.applies(HistorySummary())).isTrue()
        assertThat(FirstTimeRule.applies(HistorySummary.of(listOf(performed("a", 8))))).isFalse()
        assertThat(FirstTimeRule.applies(HistorySummary.of(listOf(performed("a", 8, status = skipped))))).isTrue()
    }
}
