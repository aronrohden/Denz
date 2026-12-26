package dk.rohden.denz.screenshot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.exercises.ui.ExerciseRow
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.exercises.ui.ExercisesTab
import dk.rohden.denz.exercises.ui.ExercisesUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

private fun name(
    setup: String,
    movement: String,
) = ExerciseName(setup, movement, "$setup $movement".trim())

private val ROWS =
    listOf(
        ExerciseRow(
            id = "chest",
            name = name("Incline", "Chest Press"),
            icon = ExerciseIcon.REPS_WEIGHT,
            muscles = listOf("Chest", "Front delts", "Triceps"),
            equipment = listOf("Barbell", "Dumbbell", "Smith Machine"),
            incomplete = false,
            unsupported = false,
            archived = false,
            alsoKnownAs = "Bench Press",
        ),
        ExerciseRow(
            id = "landmine",
            name = name("", "Landmine Press"),
            icon = ExerciseIcon.REPS_WEIGHT,
            muscles = emptyList(),
            equipment = emptyList(),
            incomplete = true,
            unsupported = true,
            archived = true,
        ),
        ExerciseRow(
            id = "row",
            name = name("Seated Single-Arm", "Row"),
            icon = ExerciseIcon.REPS_WEIGHT,
            muscles = listOf("Upper back", "Lats"),
            equipment = listOf("Extra Long Resistance Band With Handles"),
            incomplete = false,
            unsupported = false,
            archived = false,
        ),
    )

@RunWith(ParameterizedRobolectricTestRunner::class)
class ExercisesScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun listMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                Surface(Modifier.fillMaxSize()) {
                    ExercisesTab(ExercisesUiState(loaded = true, rows = ROWS), {}, {}, PaddingValues())
                }
            }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("Exercises", case)
    }

    // A test-only host: the card that shows a chosen option arrives with a later feature.
    @Test
    fun titlesMatchTheirGoldenAndAreAccessible() {
        rule.setContent {
            MatrixHost {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        ExerciseTitle(name("Incline Dumbbell", "Chest Press"))
                        ExerciseTitle(name("Seated Single-Arm Extra Long Resistance Band", "Row"))
                        ExerciseTitle(name("Bodyweight", "Pull-Up"))
                    }
                }
            }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("ExerciseTitle", case)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
