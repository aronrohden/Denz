package dk.rohden.denz.screenshot

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.workout.ui.PrimaryAction
import dk.rohden.denz.workout.ui.WorkoutCallbacks
import dk.rohden.denz.workout.ui.WorkoutExerciseModel
import dk.rohden.denz.workout.ui.WorkoutScreen
import dk.rohden.denz.workout.ui.WorkoutSetModel
import dk.rohden.denz.workout.ui.WorkoutUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** "Updating records" at the largest font, where there is no room for its pill beside the gym chip. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class UpdatingRecordsScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theUpdatingLineMatchesItsGoldenAndIsAccessible() {
        val set =
            WorkoutSetModel(
                id = "one",
                number = 1,
                status = SetProgress.CURRENT,
                values = SetValues(reps = 8, weightKg = 60.0),
                fields = listOf(SetField.REPS, SetField.WEIGHT),
            )
        val state =
            WorkoutUiState(
                loaded = true,
                name = "Push",
                exercises =
                    listOf(
                        WorkoutExerciseModel(
                            id = "press",
                            name = ExerciseName("Barbell", "Bench press", "Barbell Bench press"),
                            sets = listOf(set),
                        ),
                    ),
                currentExerciseId = "press",
                primary = PrimaryAction.SetDone("one"),
                updatingRecords = 40,
            )
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    WorkoutScreen(state, WorkoutCallbacks(), exerciseTitle = { ExerciseTitle(it) })
                }
            }
        }

        rule.onNodeWithContentDescription("Updating records 40%").assertIsDisplayed()
        rule.checkAccessibility(exemptingTheValueFieldsFromContrast("8", "60", "Reps", "Weight (kg)"))
        rule.captureMatrixScreenshot("WorkoutUpdatingRecords", case)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.of(Device.Phone).filter { it.fontScale > 1f }
    }
}
