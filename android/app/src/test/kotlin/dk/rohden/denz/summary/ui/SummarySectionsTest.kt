package dk.rohden.denz.summary.ui

import assertk.assertThat
import assertk.assertions.containsExactly
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.workout.Volume
import dk.rohden.denz.summary.ui.SummarySection.NOTHING_LOGGED
import dk.rohden.denz.summary.ui.SummarySection.REVIEW_NOTE
import dk.rohden.denz.summary.ui.SummarySection.STATS
import dk.rohden.denz.summary.ui.SummarySection.VICTORIES
import dk.rohden.denz.summary.ui.SummarySection.VOLUME
import dk.rohden.denz.summary.ui.SummarySection.WORKOUT_DONE
import org.junit.Test

class SummarySectionsTest {
    private val victory = SummaryVictory("press/barbell", "Press", WeightConvention.Known.TOTAL_INCL_BAR, emptyList())
    private val lifted =
        SummaryUiState(loaded = true, stats = SessionStats(anyCompleted = true), volume = Volume(8_450.0))

    private fun order(state: SummaryUiState) = assertThat(SummarySections.order(state))

    @Test
    fun victoriesLeadFollowedByTheStatsAndThenTheVolume() {
        order(lifted.copy(victories = listOf(victory))).containsExactly(VICTORIES, STATS, VOLUME)
    }

    @Test
    fun theReviewNoteComesBeforeEverything() {
        order(lifted.copy(victories = listOf(victory), skippedByAutoFinish = 2))
            .containsExactly(REVIEW_NOTE, VICTORIES, STATS, VOLUME)
    }

    @Test
    fun withoutVictoriesTheVolumeLeads() {
        order(lifted).containsExactly(VOLUME, STATS)
    }

    @Test
    fun aDistanceAloneLeadsAsTheVolumeDoes() {
        order(lifted.copy(volume = null, distanceM = 5_000.0)).containsExactly(VOLUME, STATS)
    }

    @Test
    fun withoutVictoriesAndVolumeTheStatsAreHeadedWorkoutDone() {
        order(lifted.copy(volume = null)).containsExactly(WORKOUT_DONE, STATS)
    }

    @Test
    fun withNothingCompletedItSaysThatNoSetsAreLogged() {
        order(SummaryUiState(loaded = true)).containsExactly(NOTHING_LOGGED, STATS)
    }
}
