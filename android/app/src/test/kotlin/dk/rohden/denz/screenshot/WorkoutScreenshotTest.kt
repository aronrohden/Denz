package dk.rohden.denz.screenshot

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.home.ui.ResumableWorkout
import dk.rohden.denz.home.ui.WorkoutEntryCard
import dk.rohden.denz.home.ui.WorkoutEntryUiState
import dk.rohden.denz.testing.string
import dk.rohden.denz.workout.ui.WorkoutExerciseModel
import dk.rohden.denz.workout.ui.WorkoutScreen
import dk.rohden.denz.workout.ui.WorkoutUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@RunWith(ParameterizedRobolectricTestRunner::class)
@OptIn(ExperimentalRoborazziApi::class)
class WorkoutScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theWorkoutMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    WorkoutScreen(
                        state =
                            WorkoutUiState(
                                loaded = true,
                                name = "Push",
                                exercises =
                                    listOf(
                                        WorkoutExerciseModel(
                                            "press",
                                            ExerciseName("Barbell", "Bench press", "Barbell Bench press"),
                                            listOf(set("warm-up", SetKind.Known.WARMUP), set("one"), set("two")),
                                        ),
                                        WorkoutExerciseModel("gone", null, listOf(set("three"))),
                                    ),
                            ),
                        onNavigateUp = {},
                        onRename = {},
                        exerciseTitle = { ExerciseTitle(it) },
                    )
                }
            }
        }

        rule.onNodeWithText("Push").assertIsDisplayed()
        rule.checkAccessibility()
        rule.captureMatrixScreenshot("Workout", case)
    }

    @Test
    fun theOfferToResumeMatchesItsGoldenAndIsAccessible() =
        assertEntry(
            "WorkoutResume",
            WorkoutEntryUiState(loaded = true, resume = ResumableWorkout("log", "Push", "Cable Row")),
            string(R.string.workout_resume, "Push · Cable Row"),
        )

    @Test
    fun theOfferToStartMatchesItsGoldenAndIsAccessible() =
        assertEntry("WorkoutStart", WorkoutEntryUiState(loaded = true), string(R.string.workout_start_empty))

    private fun assertEntry(
        subject: String,
        state: WorkoutEntryUiState,
        offer: String,
    ) {
        rule.setContent {
            MatrixHost { WorkoutEntryCard(state, onStartEmpty = {}, onResume = {}) }
        }

        rule.onNodeWithText(offer).assertIsDisplayed()
        rule.checkAccessibility()
        rule.captureMatrixScreenshot(subject, case)
    }

    private fun set(
        id: String,
        kind: SetKind = SetKind.Known.WORKING,
    ) = WorkoutSet(
        id = id,
        position = 0,
        kind = kind,
        status = SetStatus.Known.PENDING,
        targets = SetValues(reps = 8, weightKg = 60.0),
    )

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
