package dk.rohden.denz.workout.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isGreaterThan
import assertk.assertions.isGreaterThanOrEqualTo
import assertk.assertions.isLessThanOrEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.PROGRESS_STRIP_TAG
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Steps
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The progress strip, the list it expands into and the list beside the current exercise on a wide window. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class WorkoutProgressScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val applied = mutableListOf<String>()

    private val callbacks =
        WorkoutCallbacks(
            onJump = { applied += "jump $it" },
            onDoNow = { applied += "do now $it" },
            onReorder = { applied += "order ${it.joinToString()}" },
        )

    private var state by mutableStateOf(
        workout(ExerciseStatus.CURRENT, ExerciseStatus.PENDING, ExerciseStatus.PENDING),
    )

    private fun show() {
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings { WorkoutScreen(state, callbacks, exerciseTitle = { ExerciseTitle(it) }) }
            }
        }
    }

    private fun strip() = rule.onNodeWithTag(PROGRESS_STRIP_TAG)

    private fun row(name: String) =
        rule.onNode(hasContentDescription(name) and hasAnyAncestor(hasTestTag(EXERCISE_LIST_TAG)))

    private fun segment(
        index: Int,
        status: ExerciseStatus,
    ) = rule.onNodeWithTag("progress_segment_${index}_${status.name}", useUnmergedTree = true)

    @Test
    fun everyStatusChangeShowsOnItsSegmentInTheNextFrame() {
        show()
        segment(0, ExerciseStatus.CURRENT).assertIsDisplayed()
        segment(1, ExerciseStatus.PENDING).assertIsDisplayed()
        rule.mainClock.autoAdvance = false

        rule.runOnIdle {
            state = workout(ExerciseStatus.COMPLETED, ExerciseStatus.CURRENT, ExerciseStatus.PENDING)
            Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeByFrame()

        segment(0, ExerciseStatus.COMPLETED).assertExists()
        segment(1, ExerciseStatus.CURRENT).assertExists()
        rule.mainClock.autoAdvance = true
        // The current one is also marked by its taller bar.
        assertThat(segment(1, ExerciseStatus.CURRENT).getBoundsInRoot().height)
            .isGreaterThan(segment(2, ExerciseStatus.PENDING).getBoundsInRoot().height)
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun fortyExercisesFitTheWidthOfASmallPhoneWithoutScrolling() {
        state = workout(*Array(40) { if (it == 0) ExerciseStatus.CURRENT else ExerciseStatus.PENDING })
        show()

        val screen = rule.onRoot().getBoundsInRoot()
        val segments =
            List(40) {
                segment(it, if (it == 0) ExerciseStatus.CURRENT else ExerciseStatus.PENDING)
                    .assertIsDisplayed()
                    .getBoundsInRoot()
            }
        segments.zipWithNext().forEach { (first, second) -> assertThat(first.right).isLessThanOrEqualTo(second.left) }
        assertThat(segments.first().left).isGreaterThanOrEqualTo(screen.left)
        assertThat(segments.last().right).isLessThanOrEqualTo(screen.right)
        assertThat(segments.last().width).isGreaterThan(0.dp)
    }

    @Test
    fun aScreenReaderReadsTheStripAsTheCountsAndTheCurrentExercise() {
        state =
            workout(
                ExerciseStatus.COMPLETED,
                ExerciseStatus.COMPLETED,
                ExerciseStatus.PARTIAL,
                ExerciseStatus.SKIPPED,
                ExerciseStatus.CURRENT,
                ExerciseStatus.PENDING,
                ExerciseStatus.PENDING,
                ExerciseStatus.PENDING,
            )
        show()

        strip()
            .assertContentDescriptionEquals("Completed: 2, partial: 1, skipped: 1, pending: 3. Current: Barbell Move 4")
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
    }

    @Test
    fun theListOpensOnATapOrASwipeUpAndClosesOnASwipeDown() {
        show()
        rule.onNodeWithTag(EXERCISE_LIST_TAG).assertDoesNotExist()

        strip().performClick()
        rule.onNodeWithTag(EXERCISE_LIST_TAG).assertIsDisplayed()

        rule.onNodeWithTag(EXERCISE_LIST_TAG).performTouchInput { swipeDown() }
        rule.onNodeWithTag(EXERCISE_LIST_TAG).assertDoesNotExist()

        strip().performTouchInput { swipeUp(startY = centerY, endY = centerY - 2000f) }
        rule.onNodeWithTag(EXERCISE_LIST_TAG).assertIsDisplayed()
    }

    @Test
    fun aTapOnAnExerciseJumpsToItAndClosesTheListAndDoNowIsOnlyForTheOthers() {
        show()
        strip().performClick()

        row("Barbell Move 2").performClick()

        assertThat(applied).containsExactly("jump e2")
        rule.onNodeWithTag(EXERCISE_LIST_TAG).assertDoesNotExist()

        strip().performClick()
        // Two of the three are not current.
        rule.onAllNodesWithText(string(R.string.workout_do_now)).assertCountEquals(2)
    }

    @Test
    fun moveUpAndDownAreOfferedToAScreenReaderAndAnnounceTheNewPlace() {
        show()
        strip().performClick()

        assertThat(rowActions("Barbell Move 0")).containsExactly(string(R.string.action_move_down))
        assertThat(rowActions("Barbell Move 2")).containsExactly(string(R.string.action_move_up))
        val moveUp =
            row("Barbell Move 2")
                .fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
                .single()
        rule.runOnIdle { moveUp.action() }

        assertThat(applied).containsExactly("order e0, e2, e1")
        rule.onNodeWithContentDescription("Barbell Move 2 moved to position 2 of 3").assertExists()
    }

    private fun rowActions(name: String) =
        row(name)
            .fetchSemanticsNode()
            .config[SemanticsActions.CustomActions]
            .map { it.label }

    @Test
    fun atTwiceTheFontSizeTheCurrentSetItsSteppersAndSetDoneShowWithoutScrolling() {
        RuntimeEnvironment.setFontScale(2f)
        show()

        val strip = strip().assertIsDisplayed().getBoundsInRoot()
        rule.onNodeWithText(string(R.string.workout_set_done)).assertIsDisplayed().assertHeightIsAtLeast(56.dp)
        val controls =
            listOf("Reps", "Weight (kg)").flatMap { field ->
                listOf(
                    rule.onNodeWithText(field),
                    rule.onNodeWithContentDescription(string(R.string.stepper_decrease, field)),
                    rule.onNodeWithContentDescription(string(R.string.stepper_increase, field)),
                )
            }
        controls.forEach {
            it.assertIsDisplayed().assertHeightIsAtLeast(56.dp)
            assertWhollyAbove(it.getBoundsInRoot(), it.fetchSemanticsNode().size.height, strip)
        }
    }

    /** A node that is scrolled partly out of view has bounds smaller than its size. */
    private fun assertWhollyAbove(
        bounds: DpRect,
        heightPx: Int,
        strip: DpRect,
    ) {
        assertThat(bounds.bottom).isLessThanOrEqualTo(strip.top)
        val visiblePx = with(rule.density) { bounds.height.roundToPx() }
        assertThat(visiblePx).isGreaterThanOrEqualTo(heightPx)
    }

    @Test
    @Config(qualifiers = "w600dp-h960dp")
    fun below840TheListIsBehindTheStrip() {
        show()

        strip().assertIsDisplayed()
        rule.onNodeWithTag(EXERCISE_LIST_TAG).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w840dp-h900dp")
    fun from840TheListSitsBesideTheCurrentExerciseAndWorksTheSame() {
        show()

        strip().assertDoesNotExist()
        val list = rule.onNodeWithTag(EXERCISE_LIST_TAG).assertIsDisplayed().getBoundsInRoot()
        val current = rule.onNodeWithTag(WORKOUT_CONTENT_TAG).assertIsDisplayed().getBoundsInRoot()
        assertThat(list.right).isLessThanOrEqualTo(current.left)
        rule.onNodeWithText(string(R.string.workout_set_done)).assertIsDisplayed()

        state = state.copy(exercises = state.exercises.map { it.copy(hasPending = true) })
        rule.onAllNodesWithText(string(R.string.workout_do_now))[0].performClick()
        row("Barbell Move 2").performClick()
        val moveUp =
            row("Barbell Move 2")
                .fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
                .single()
        rule.runOnIdle { moveUp.action() }

        assertThat(applied).containsExactly("do now e1", "jump e2", "order e0, e2, e1")
        rule.onNodeWithTag(EXERCISE_LIST_TAG).assertIsDisplayed()
    }

    private fun workout(vararg statuses: ExerciseStatus): WorkoutUiState {
        val exercises =
            statuses.mapIndexed { index, status ->
                WorkoutExerciseModel(
                    id = "e$index",
                    name = ExerciseName("Barbell", "Move $index", "Barbell Move $index"),
                    sets = listOf(set("s$index", status)),
                    status = status,
                    workingSets = 1,
                    hasPending = status == ExerciseStatus.CURRENT || status == ExerciseStatus.PENDING,
                )
            }
        val current = exercises.firstOrNull { it.status == ExerciseStatus.CURRENT }
        return WorkoutUiState(
            loaded = true,
            name = "Push",
            exercises = exercises,
            currentExerciseId = current?.id,
            primary = current?.let { PrimaryAction.SetDone(it.sets.first().id) } ?: PrimaryAction.Finish,
        )
    }

    private fun set(
        id: String,
        status: ExerciseStatus,
    ) = WorkoutSetModel(
        id = id,
        number = 1,
        status = if (status == ExerciseStatus.CURRENT) SetProgress.CURRENT else SetProgress.PENDING,
        values = SetValues(reps = 8, weightKg = 60.0),
        fields = listOf(SetField.REPS, SetField.WEIGHT),
        steps =
            mapOf(
                SetField.REPS to Steps(down = 7.0, up = 9.0),
                SetField.WEIGHT to Steps(down = 57.5, up = 62.5),
            ),
    )
}
