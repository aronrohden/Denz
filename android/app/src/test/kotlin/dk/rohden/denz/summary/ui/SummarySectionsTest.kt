package dk.rohden.denz.summary.ui

import assertk.assertThat
import assertk.assertions.containsExactly
import dk.rohden.denz.data.summary.SessionAchievement
import dk.rohden.denz.data.summary.SessionGoalProgress
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.workout.Volume
import dk.rohden.denz.summary.ui.SummarySection.BODY_CARD
import dk.rohden.denz.summary.ui.SummarySection.NOTHING_LOGGED
import dk.rohden.denz.summary.ui.SummarySection.REVIEW_NOTE
import dk.rohden.denz.summary.ui.SummarySection.STATS
import dk.rohden.denz.summary.ui.SummarySection.UPDATING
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
    fun aRecalculationWithoutAListedPbIsToldAfterTheReviewNote() {
        order(lifted.copy(updatingRecords = 40, skippedByAutoFinish = 2))
            .containsExactly(REVIEW_NOTE, UPDATING, VOLUME, STATS)
    }

    @Test
    fun aRecalculationWithAListedPbIsToldWithTheVictories() {
        order(lifted.copy(updatingRecords = 40, victories = listOf(victory))).containsExactly(VICTORIES, STATS, VOLUME)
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

    private val goal = SessionGoalProgress("weekly", "4 sessions/week", 0.5f, 0.75f, false)

    @Test
    fun withoutPbsGoalProgressLeadsBeforeTheVolume() {
        order(lifted.copy(goals = listOf(goal))).containsExactly(VICTORIES, STATS, VOLUME)
    }

    @Test
    fun anAchievementLeadsAsAPbDoes() {
        order(lifted.copy(achievements = listOf(SessionAchievement("a", "Bench 100 kg", "trophy"))))
            .containsExactly(VICTORIES, STATS, VOLUME)
    }

    @Test
    fun theDueBodyCardComesAfterTheVolume() {
        order(lifted.copy(victories = listOf(victory), bodyCardDue = true))
            .containsExactly(VICTORIES, STATS, VOLUME, BODY_CARD)
    }

    @Test
    fun goalProgressOfAWorkoutWithNothingCompletedFollowsThatNoSetsAreLogged() {
        order(SummaryUiState(loaded = true, goals = listOf(goal))).containsExactly(NOTHING_LOGGED, VICTORIES, STATS)
    }
}
