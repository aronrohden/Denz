package dk.rohden.denz.screenshot

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import dk.rohden.denz.designsystem.PROGRESS_STRIP_TAG
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.workout.ui.EXERCISE_LIST_TAG
import dk.rohden.denz.workout.ui.PrimaryAction
import dk.rohden.denz.workout.ui.WorkoutCallbacks
import dk.rohden.denz.workout.ui.WorkoutExerciseModel
import dk.rohden.denz.workout.ui.WorkoutScreen
import dk.rohden.denz.workout.ui.WorkoutSetModel
import dk.rohden.denz.workout.ui.WorkoutUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The workout at the widths around where the list moves from the strip to a pane of its own. */
@RunWith(RobolectricTestRunner::class)
class WorkoutPanesScreenshotTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    @Config(qualifiers = "w600dp-h960dp")
    fun at600TheListIsBehindTheStrip() {
        show()

        rule.onNodeWithTag(PROGRESS_STRIP_TAG).assertIsDisplayed()
        rule.onNodeWithTag(EXERCISE_LIST_TAG).assertDoesNotExist()
        capture(600)
    }

    @Test
    @Config(qualifiers = "w840dp-h900dp")
    fun at840TheListIsAPane() = assertPanes(840)

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun at1280TheListIsAPane() = assertPanes(1280)

    private fun assertPanes(width: Int) {
        show()

        rule.onNodeWithTag(EXERCISE_LIST_TAG).assertIsDisplayed()
        rule.onNodeWithTag(PROGRESS_STRIP_TAG).assertDoesNotExist()
        // As in WorkoutScreenshotTest, the fields' outlines are only anti-aliased pixels at mdpi.
        rule.checkAccessibility(exemptingTheValueFieldsFromContrast("8", "60", "Reps", "Weight (kg)"))
        capture(width)
    }

    private fun capture(width: Int) = rule.onRoot().captureRoboImage("src/test/screenshots/WorkoutPanes_$width.png")

    private fun show() {
        val exercises =
            listOf(
                exercise("press", "Bench press", ExerciseStatus.CURRENT),
                exercise("fly", "Chest fly", ExerciseStatus.COMPLETED),
                exercise("rows", "Row", ExerciseStatus.PENDING),
            )
        val state =
            WorkoutUiState(
                loaded = true,
                name = "Push",
                exercises = exercises,
                currentExerciseId = "press",
                primary = PrimaryAction.SetDone("press-set"),
            )
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    WorkoutScreen(state, WorkoutCallbacks(), exerciseTitle = { ExerciseTitle(it) })
                }
            }
        }
    }

    private fun exercise(
        id: String,
        movement: String,
        status: ExerciseStatus,
    ) = WorkoutExerciseModel(
        id = id,
        name = ExerciseName("Barbell", movement, "Barbell $movement"),
        sets =
            listOf(
                WorkoutSetModel(
                    id = "$id-set",
                    number = 1,
                    status = if (status == ExerciseStatus.CURRENT) SetProgress.CURRENT else SetProgress.PENDING,
                    values = SetValues(reps = 8, weightKg = 60.0),
                    fields = listOf(SetField.REPS, SetField.WEIGHT),
                ),
            ),
        status = status,
        workingSets = 1,
        hasPending = status != ExerciseStatus.COMPLETED,
    )
}
