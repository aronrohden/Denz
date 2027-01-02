package dk.rohden.denz.workout.ui

import android.view.HapticFeedbackConstants
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.navigation.NavDestination.Companion.hasRoute
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import assertk.assertions.isNotEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.AddExercise
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.navigation.WorkoutRoute
import dk.rohden.denz.testing.storeFinishedWorkout
import dk.rohden.denz.testing.string
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import java.time.Duration

private const val TIMEOUT_MILLIS = 5_000L
private const val BADGE = "New PB · Heaviest"
private const val ESTIMATE_BADGE = "New PB · Estimated 1RM"
private const val ANNOUNCEMENT_START = "New personal record, "

/**
 * A new record on the workout screen of a device that has no account and uses no network. Before today the press was
 * done with 80 kg × 5, which estimates 93.3 kg.
 */
internal class WorkoutNewRecordFlowTest : WorkoutFlowBase() {
    private fun startAfterEarlierRecord(
        sets: Int = 2,
        haptics: Boolean = true,
    ) {
        data.seed()
        data.useWeightUnit(WeightUnit.KG)
        data.addChestExercise("press", "Bench press")
        val earlier =
            WorkoutExercise(
                id = "earlier-entry",
                position = 0,
                exerciseId = "press",
                optionId = "press-option",
                plannedOptionId = null,
                blockId = null,
                trackingType = TrackingType.Known.REPS_WEIGHT,
                convention = WeightConvention.Known.TOTAL_INCL_BAR,
                sets =
                    listOf(
                        WorkoutSet(
                            "earlier-set",
                            0,
                            SetKind.Known.WORKING,
                            SetStatus.Known.COMPLETED,
                            SetValues(reps = 5, weightKg = 80.0),
                        ),
                    ),
            )
        data.storeFinishedWorkout("earlier", clock.instant().minus(Duration.ofDays(7)), earlier)
        if (!haptics) runBlocking { workouts.device.setSetDoneHaptics(false) }
        startQuickWithSets(sets)
        awaitShown("PB 80 kg × 5")
    }

    private fun setDone(
        weight: String,
        reps: String = "5",
    ) {
        val done = statuses().count { it == SetStatus.Known.COMPLETED }
        rule.onNodeWithText("Reps").performTextReplacement(reps)
        rule.onNodeWithText("Weight (kg)").performTextReplacement(weight)
        rule.waitUntil(TIMEOUT_MILLIS) { isEnabled(string(R.string.workout_set_done)) }
        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { statuses().count { it == SetStatus.Known.COMPLETED } == done + 1 }
    }

    /** Sets a record and steps frame by frame until it is announced, which lasts as long as the celebration. */
    private fun setRecordAndAwaitAnnouncement(
        weight: String,
        reps: String = "5",
    ) {
        rule.onNodeWithText("Reps").performTextReplacement(reps)
        rule.onNodeWithText("Weight (kg)").performTextReplacement(weight)
        rule.waitUntil(TIMEOUT_MILLIS) { isEnabled(string(R.string.workout_set_done)) }
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText(string(R.string.workout_set_done)).performClick()
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.mainClock.advanceTimeByFrame()
            announcements().fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun announcements() = rule.onAllNodesWithContentDescription(ANNOUNCEMENT_START, substring = true)

    private fun badges(text: String = BADGE) = rule.onAllNodesWithText(text, useUnmergedTree = true)

    private fun awaitBadges(
        count: Int,
        text: String = BADGE,
    ) = rule.waitUntil(TIMEOUT_MILLIS) { badges(text).fetchSemanticsNodes().size == count }

    private fun openDetails(badge: String) {
        awaitShown(badge).performTouchInput { click() }
    }

    private fun haptic() = shadowOf(view).lastHapticFeedbackPerformed()

    @Test
    fun aNewHeaviestSetShowsOneBadgeWithTheTrophyAlthoughTheEstimateIsBeatenToo() {
        startAfterEarlierRecord()

        setDone("82.5")

        awaitBadges(1)
        badges(ESTIMATE_BADGE).assertCountEquals(0)
        rule
            .onAllNodesWithContentDescription(string(R.string.record_new_personal_record), useUnmergedTree = true)
            .assertCountEquals(1)
    }

    @Test
    fun undoingTheLastSetRemovesTheBadgeAndShowsThePreviousRecordAgain() {
        startAfterEarlierRecord()
        setDone("82.5")
        awaitBadges(1)
        awaitShown("PB 82.5 kg × 5")

        awaitShown(string(R.string.action_undo)).performClick()

        awaitBadges(0)
        awaitShown("PB 80 kg × 5")
    }

    @Test
    fun aWarmUpThatBeatsTheRecordShowsNoBadge() {
        startAfterEarlierRecord()
        rule.runOnIdle {
            workouts.store.apply(
                CompleteSet("added-0", SetValues(reps = 5, weightKg = 70.0)),
            )
        }
        val warmUp =
            workouts.store.workout.value!!
                .exercises
                .single()
                .let { entry ->
                    entry.copy(
                        id = "warm-entry",
                        position = 1,
                        sets =
                            listOf(
                                WorkoutSet(
                                    "warm",
                                    0,
                                    SetKind.Known.WARMUP,
                                    SetStatus.Known.COMPLETED,
                                    SetValues(reps = 5, weightKg = 85.0),
                                ),
                            ),
                    )
                }

        rule.runOnIdle { workouts.store.apply(AddExercise(warmUp)) }
        openList()

        awaitShown("PB 80 kg × 5")
        rule.onAllNodesWithText("New PB", substring = true, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun aSetBeatingSeveralRecordsShowsOneBadgeWhoseDetailsListThemAll() {
        startAfterEarlierRecord()
        setDone("85")
        awaitBadges(1)
        badges(ESTIMATE_BADGE).assertCountEquals(0)

        openDetails(BADGE)

        awaitShown("Heaviest 85 kg × 5")
        awaitShown("Estimated 1RM 99.2 kg")
    }

    @Test
    fun aSetNotBeatingTheMainRecordNamesTheEstimateAndListsTheRepRecord() {
        startAfterEarlierRecord()
        setDone("80", reps = "7")
        awaitBadges(1, ESTIMATE_BADGE)
        badges().assertCountEquals(0)

        openDetails(ESTIMATE_BADGE)

        awaitShown("Estimated 1RM 98.7 kg")
        awaitShown("Most reps at 80 kg: 7")
    }

    @Test
    fun bothSetsOfTwoRecordsInOneWorkoutAreNewHeaviestRecords() {
        startAfterEarlierRecord(sets = 3)

        setDone("82.5")
        awaitBadges(1)
        setDone("85")

        awaitBadges(2)
    }

    @Test
    fun aNewRecordGivesOneHeavierHapticAfterTheSetDoneOne() {
        startAfterEarlierRecord()

        setDone("82.5")

        rule.waitUntil(TIMEOUT_MILLIS) { haptic() == HapticFeedbackConstants.LONG_PRESS }
    }

    @Test
    fun aNewRecordGivesNoHapticWhenHapticsAreOff() {
        startAfterEarlierRecord(haptics = false)

        setRecordAndAwaitAnnouncement("82.5")

        assertThat(haptic()).isNotEqualTo(HapticFeedbackConstants.LONG_PRESS)
        assertThat(haptic()).isNotEqualTo(HapticFeedbackConstants.CONFIRM)
    }

    @Test
    fun aNewRecordIsAnnouncedPolitelyWithItsValueInWords() {
        startAfterEarlierRecord()

        setRecordAndAwaitAnnouncement("82.5")

        rule
            .onNodeWithContentDescription("New personal record, heaviest, 82.5 kilograms times 5")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        assertThat(haptic()).isEqualTo(HapticFeedbackConstants.LONG_PRESS)
    }

    @Test
    fun aSetBeatingSeveralRecordsIsAnnouncedOnceWithTheNamedOne() {
        startAfterEarlierRecord()

        setRecordAndAwaitAnnouncement("85")

        announcements().assertCountEquals(1)
        announcements()[0].assert(hasContentDescription("New personal record, heaviest, 85 kilograms times 5"))
    }

    @Test
    fun theLastSetOfTheLastExerciseIsStillAnnounced() {
        startAfterEarlierRecord(sets = 1)

        setRecordAndAwaitAnnouncement("82.5")

        assertThat(haptic()).isEqualTo(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun addFly() {
        data.addChestExercise("fly", "Chest fly")
        rule.runOnIdle {
            workouts.store.apply(
                AddExercise(
                    WorkoutExercise(
                        id = "fly-entry",
                        position = 1,
                        exerciseId = "fly",
                        optionId = "fly-option",
                        plannedOptionId = null,
                        blockId = null,
                        trackingType = TrackingType.Known.REPS_WEIGHT,
                        convention = WeightConvention.Known.TOTAL_INCL_BAR,
                        sets = listOf(WorkoutSet("fly-set", 0, SetKind.Known.WORKING)),
                    ),
                ),
            )
        }
        rule.waitForIdle()
    }

    private fun briefBadge() = rule.onAllNodesWithTag(BRIEF_BADGE_TAG)

    private fun inBriefBadge(text: String) =
        rule.onNode(hasText(text) and hasAnyAncestor(hasTestTag(BRIEF_BADGE_TAG)), useUnmergedTree = true)

    private fun awaitBriefBadge() =
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.mainClock.advanceTimeByFrame()
            briefBadge().fetchSemanticsNodes().isNotEmpty()
        }

    /**
     * Waits for the screen's state, which is put together on a background dispatcher, and shows it. The virtual clock
     * moves by these two frames only, however long the state takes.
     */
    private fun showStateWhere(condition: (WorkoutUiState) -> Boolean) {
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.waitForIdle()
            condition(checkNotNull(workoutModel).uiState.value)
        }
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
    }

    @Test
    fun aRecordOnTheLastSetOfAnExerciseIsCelebratedOnTheBriefBadgeForAboutTwoSeconds() {
        startAfterEarlierRecord(sets = 1)
        addFly()

        setRecordAndAwaitAnnouncement("82.5")
        awaitBriefBadge()

        assertThat(currentExercise()).isEqualTo("fly")
        inBriefBadge(BADGE).assertIsDisplayed()
        inBriefBadge("Barbell Bench press").assertIsDisplayed()
        announcements().assertCountEquals(1)
        assertThat(haptic()).isEqualTo(HapticFeedbackConstants.LONG_PRESS)
        rule.mainClock.advanceTimeBy(1_800)
        briefBadge().assertCountEquals(1)
        val late = rule.mainClock.currentTime
        rule.mainClock.advanceTimeBy(900)
        showStateWhere { it.pbCelebration == null }
        briefBadge().assertCountEquals(0)
        announcements().assertCountEquals(0)
        assertThat(rule.mainClock.currentTime - late).isLessThan(1_000L)
    }

    @Test
    fun aRecordWhoseSetStaysInViewHasNoBriefBadge() {
        startAfterEarlierRecord()

        setRecordAndAwaitAnnouncement("82.5")

        var brief = false
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.mainClock.advanceTimeByFrame()
            brief = brief || briefBadge().fetchSemanticsNodes().isNotEmpty()
            announcements().fetchSemanticsNodes().isEmpty()
        }
        assertThat(brief).isEqualTo(false)
        awaitBadges(1)
    }

    @Test
    fun undoingTheSetRemovesTheBriefBadgeAtOnce() {
        startAfterEarlierRecord(sets = 1)
        addFly()
        setRecordAndAwaitAnnouncement("82.5")
        awaitBriefBadge()
        showStateWhere { it.canUndoSet }
        val shownAt = rule.mainClock.currentTime

        rule.onNodeWithText(string(R.string.action_undo)).performClick()
        showStateWhere { it.pbCelebration == null }

        briefBadge().assertCountEquals(0)
        assertThat(rule.mainClock.currentTime - shownAt).isLessThan(1_000L)
    }

    @Test
    fun aRecordSetFromTheNotificationHasNoBriefBadgeAlsoWhenItsSetIsOutOfView() {
        startAfterEarlierRecord(sets = 1)
        addFly()
        rule.onNodeWithContentDescription(string(R.string.workout_minimise)).performClick()
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.waitForIdle()
            navController.currentDestination?.hasRoute<WorkoutRoute>() != true
        }

        rule.runOnIdle { workouts.store.apply(CompleteSet("added-0", SetValues(reps = 5, weightKg = 82.5))) }
        rule.runOnUiThread {
            navController.navigate(
                WorkoutRoute(
                    workouts.store.workout.value!!
                        .id,
                ),
            )
        }
        awaitExercise("Barbell Chest fly")

        briefBadge().assertCountEquals(0)
        announcements().assertCountEquals(0)
        assertThat(haptic()).isNotEqualTo(HapticFeedbackConstants.LONG_PRESS)
    }

    @Test
    fun aRecordSetCompletedWhileTheScreenIsNotShownGetsTheBadgeOnly() {
        startAfterEarlierRecord()
        rule.onNodeWithContentDescription(string(R.string.workout_minimise)).performClick()
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.waitForIdle()
            navController.currentDestination?.hasRoute<WorkoutRoute>() != true
        }

        // As the pinned notification does.
        rule.runOnIdle { workouts.store.apply(CompleteSet("added-0", SetValues(reps = 5, weightKg = 82.5))) }
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread {
            navController.navigate(
                WorkoutRoute(
                    workouts.store.workout.value!!
                        .id,
                ),
            )
        }
        var announced = false
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.mainClock.advanceTimeByFrame()
            announced = announced || announcements().fetchSemanticsNodes().isNotEmpty()
            badges().fetchSemanticsNodes().isNotEmpty()
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        awaitBadges(1)
        assertThat(announced).isEqualTo(false)
        announcements().assertCountEquals(0)
        assertThat(haptic()).isNotEqualTo(HapticFeedbackConstants.LONG_PRESS)
    }
}
