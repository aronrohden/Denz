package dk.rohden.denz.screenshot

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.PROGRESS_STRIP_TAG
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Steps
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.logdetail.ui.LogDetailScreen
import dk.rohden.denz.logdetail.ui.LogDetailUiState
import dk.rohden.denz.logdetail.ui.LogExerciseModel
import dk.rohden.denz.logdetail.ui.LogSetModel
import dk.rohden.denz.testing.string
import dk.rohden.denz.workout.ui.MiniBarExercise
import dk.rohden.denz.workout.ui.MiniBarUiState
import dk.rohden.denz.workout.ui.MiniWorkoutBar
import dk.rohden.denz.workout.ui.PrimaryAction
import dk.rohden.denz.workout.ui.RestModel
import dk.rohden.denz.workout.ui.RestNext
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
import java.time.Instant

private const val SETTLING_FRAMES = 120

/** The screens of a workout on a phone on its side at twice the font size. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@OptIn(ExperimentalRoborazziApi::class)
class WorkoutLandscapeScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theWorkoutShowsTheCurrentSetAndIsAccessible() {
        showWorkout()

        rule.onNodeWithText(string(R.string.workout_set_done)).assertIsDisplayed()
        listOf("Reps", "Weight (kg)").forEach {
            rule.onNodeWithContentDescription(string(R.string.stepper_increase, it)).assertIsDisplayed()
            rule.onNodeWithContentDescription(string(R.string.stepper_decrease, it)).assertIsDisplayed()
        }
        rule.checkAccessibility(exemptingTheValueFieldsFromContrast("8", "60", "Reps", "Weight (kg)"))
        rule.captureMatrixScreenshot("WorkoutLandscape", case)
    }

    @Test
    fun theWorkoutOnOnePaneExpandsToItsListAndIsAccessible() {
        org.robolectric.RuntimeEnvironment.setQualifiers("w780dp-h336dp")
        showWorkout()

        rule.onNodeWithTag(PROGRESS_STRIP_TAG).performSemanticsAction(SemanticsActions.OnClick)

        rule.checkAccessibility(exemptingTheValueFieldsFromContrast("8", "60", "Reps", "Weight (kg)"))
        rule.captureMatrixScreenshot("WorkoutLandscapeList", case)
    }

    @Test
    fun aRestShowsItsTimeAndButtonsAndIsAccessible() {
        val timer = RestTimer("press-1", "log", "press-1", Instant.EPOCH, Instant.EPOCH.plusSeconds(90), 90)
        val next = RestNext("Barbell Bench press", 2, 3, SetValues(reps = 8, weightKg = 60.0), false)
        showWorkout(RestModel(timer, next), WorkoutCallbacks(restMillisLeft = { 72_000 }))

        listOf("1:12", string(R.string.workout_rest_skip), string(R.string.workout_rest_extend)).forEach {
            rule.onNodeWithText(it, useUnmergedTree = true).assertIsDisplayed()
        }
        rule.onNodeWithText(string(R.string.workout_set_done)).assertIsDisplayed()
        rule.checkAccessibility(exemptingTheValueFieldsFromContrast("8", "60", "Reps", "Weight (kg)"))
        rule.captureMatrixScreenshot("WorkoutRestLandscape", case)
    }

    @Test
    fun theMiniWorkoutBarIsAccessible() {
        val workout = MiniBarUiState("log", "Push", 0, MiniBarExercise("Barbell Bench press", 2, 3))
        rule.setContent {
            MatrixHost { MiniWorkoutBar(workout, elapsedSeconds = { 754 }, onOpen = {}) }
        }

        rule.onNodeWithText("12:34", useUnmergedTree = true).assertIsDisplayed()
        rule.checkAccessibility()
        rule.captureMatrixScreenshot("MiniWorkoutBarLandscape", case)
    }

    @Test
    fun theLogOfAWorkoutIsAccessible() {
        val set =
            LogSetModel(
                id = "one",
                number = 1,
                status = SetProgress.COMPLETED,
                values = SetValues(reps = 8, weightKg = 60.0),
                editable = true,
                fields = listOf(SetField.REPS, SetField.WEIGHT),
            )
        val log =
            LogDetailUiState(
                loaded = true,
                name = "Push",
                outcome = WorkoutState.Known.COMPLETED,
                editable = true,
                exercises =
                    listOf(
                        LogExerciseModel(
                            id = "press",
                            name = ExerciseName("Barbell", "Bench press", "Barbell Bench press"),
                            assisted = false,
                            status = ExerciseStatus.COMPLETED,
                            editable = true,
                            canAddSet = true,
                            sets = listOf(set),
                        ),
                    ),
            )
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    LogDetailScreen(log, onNavigateUp = {}, exerciseTitle = { ExerciseTitle(it) })
                }
            }
        }

        // Without a touch, whose ripple would be in the golden.
        rule.onNodeWithText("Set 1").performSemanticsAction(SemanticsActions.OnClick)
        rule.checkAccessibility(exemptingTheValueFieldsFromContrast("8", "60", "Reps", "Weight (kg)"))
        rule.captureMatrixScreenshot("WorkoutLogDetailLandscape", case)
    }

    private fun showWorkout(
        rest: RestModel? = null,
        callbacks: WorkoutCallbacks = WorkoutCallbacks(),
    ) {
        val state =
            WorkoutUiState(
                loaded = true,
                name = "Push",
                exercises =
                    listOf(
                        exercise("press", "Bench press", ExerciseStatus.CURRENT),
                        exercise("rows", "Row", ExerciseStatus.PENDING),
                    ),
                currentExerciseId = "press",
                primary = PrimaryAction.SetDone("press-2"),
                canUndoSet = true,
                rest = rest,
            )
        // The current set is scrolled into view by collapsing the top bar. Where that animation ends depends on how its
        // frames fall between the layouts, so each frame is stepped and laid out by itself.
        rule.mainClock.autoAdvance = false
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    WorkoutScreen(state, callbacks, exerciseTitle = { ExerciseTitle(it) })
                }
            }
        }
        repeat(SETTLING_FRAMES) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }
        rule.mainClock.autoAdvance = true
    }

    private fun exercise(
        id: String,
        movement: String,
        status: ExerciseStatus,
    ) = WorkoutExerciseModel(
        id = id,
        name = ExerciseName("Barbell", movement, "Barbell $movement"),
        sets =
            List(3) {
                WorkoutSetModel(
                    id = "$id-${it + 1}",
                    number = it + 1,
                    status =
                        when {
                            status != ExerciseStatus.CURRENT || it > 1 -> SetProgress.PENDING
                            it == 1 -> SetProgress.CURRENT
                            else -> SetProgress.COMPLETED
                        },
                    values = SetValues(reps = 8, weightKg = 60.0),
                    fields = listOf(SetField.REPS, SetField.WEIGHT),
                    steps =
                        mapOf(
                            SetField.REPS to Steps(down = 7.0, up = 9.0),
                            SetField.WEIGHT to Steps(down = 57.5, up = 62.5),
                        ),
                )
            },
        status = status,
        workingSets = 3,
        hasPending = true,
        canAddSet = status == ExerciseStatus.CURRENT,
    )

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.of(Device.Landscape).filter { it.fontScale == 2.0f }
    }
}
