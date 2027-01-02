package dk.rohden.denz.workout.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import assertk.assertThat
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

private const val SET_COUNT = 8

/** At twice the font size, what SET DONE logs and SET DONE itself show without scrolling, wherever the set is. */
@RunWith(RobolectricTestRunner::class)
class WorkoutAccessibilityScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private var state by mutableStateOf(workout(current = 6))

    @Test
    @Config(qualifiers = "w411dp-h843dp")
    fun inPortraitWithManyEarlierSets() = assertTheCurrentSetShows()

    // A phone on its side, less its system bars: wide enough for the list beside the exercise.
    @Test
    @Config(qualifiers = "w891dp-h363dp-land")
    fun inLandscapeWithTwoPanes() = assertTheCurrentSetShows()

    // A narrower one, with the list behind the strip.
    @Test
    @Config(qualifiers = "w780dp-h336dp-land")
    fun inLandscapeWithTheStrip() = assertTheCurrentSetShows()

    @Test
    @Config(qualifiers = "w891dp-h363dp-land")
    fun inLandscapeOnTheFirstSet() {
        state = workout(current = 0)

        assertTheCurrentSetShows()
    }

    private fun show() {
        RuntimeEnvironment.setFontScale(2f)
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    WorkoutScreen(state, WorkoutCallbacks(), exerciseTitle = { ExerciseTitle(it) })
                }
            }
        }
        rule.waitForIdle()
    }

    private fun assertTheCurrentSetShows() {
        show()

        assertValuesShow()
        state = workout(current = SET_COUNT - 1)
        rule.waitForIdle()
        assertValuesShow()
        // Undo takes the screen back.
        state = workout(current = 2)
        rule.waitForIdle()
        assertValuesShow()
    }

    private fun assertValuesShow() {
        val content = rule.onNodeWithTag(WORKOUT_CONTENT_TAG).getBoundsInRoot()
        val strip = rule.onAllNodesWithTag(PROGRESS_STRIP_TAG).fetchSemanticsNodes().isNotEmpty()
        val bottom = if (strip) rule.onNodeWithTag(PROGRESS_STRIP_TAG).getBoundsInRoot().top else content.bottom
        listOf("Reps", "Weight (kg)").forEach { field ->
            val controls =
                listOf(
                    rule.onNodeWithText(field),
                    rule.onNodeWithContentDescription(string(R.string.stepper_decrease, field)),
                    rule.onNodeWithContentDescription(string(R.string.stepper_increase, field)),
                )
            controls.forEach {
                it.assertIsDisplayed().assertHeightIsAtLeast(56.dp)
                it.assertWhollyWithin(content.top.value, bottom.value)
            }
        }
        val done = rule.onNodeWithText(string(R.string.workout_set_done))
        done.assertIsDisplayed().assertHeightIsAtLeast(56.dp)
        done.assertWhollyWithin(
            0f,
            RuntimeEnvironment
                .getApplication()
                .resources.configuration.screenHeightDp
                .toFloat(),
        )
    }

    /** A node that is scrolled partly out of view has bounds smaller than its size. */
    private fun SemanticsNodeInteraction.assertWhollyWithin(
        top: Float,
        bottom: Float,
    ) {
        val bounds = getBoundsInRoot()
        assertThat(bounds.top.value).isGreaterThanOrEqualTo(top)
        assertThat(bounds.bottom.value).isLessThanOrEqualTo(bottom)
        val visiblePx = with(rule.density) { bounds.height.roundToPx() }
        assertThat(visiblePx).isGreaterThanOrEqualTo(fetchSemanticsNode().size.height)
    }

    private fun workout(current: Int): WorkoutUiState {
        val sets =
            List(SET_COUNT) { index ->
                val status =
                    when {
                        index < current -> SetProgress.COMPLETED
                        index == current -> SetProgress.CURRENT
                        else -> SetProgress.PENDING
                    }
                WorkoutSetModel(
                    id = "set-$index",
                    number = index + 1,
                    status = status,
                    values = SetValues(reps = 8, weightKg = 62.5),
                    fields = listOf(SetField.REPS, SetField.WEIGHT),
                    steps =
                        mapOf(
                            SetField.REPS to Steps(down = 7.0, up = 9.0),
                            SetField.WEIGHT to Steps(down = 60.0, up = 65.0),
                        ),
                    references = SetReferences(target = SetValues(reps = 8, weightKg = 60.0)),
                )
            }
        val exercise =
            WorkoutExerciseModel(
                id = "press",
                name = ExerciseName("Barbell", "Incline bench press", "Barbell Incline bench press"),
                sets = sets,
                status = ExerciseStatus.CURRENT,
                workingSets = SET_COUNT,
                hasPending = true,
                planNote = "Pause at the bottom and keep the back straight",
            )
        return WorkoutUiState(
            loaded = true,
            name = "Push",
            exercises = listOf(exercise),
            currentExerciseId = "press",
            primary = PrimaryAction.SetDone("set-$current"),
            canUndoSet = current > 0,
        )
    }
}
