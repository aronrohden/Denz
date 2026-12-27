package dk.rohden.denz.screenshot

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.portable.InvalidCategory
import dk.rohden.denz.domain.portable.PortableError
import dk.rohden.denz.domain.portable.UnitType
import dk.rohden.denz.portable.data.ItemCount
import dk.rohden.denz.portable.ui.ImportActions
import dk.rohden.denz.portable.ui.ImportPreview
import dk.rohden.denz.portable.ui.ImportScreen
import dk.rohden.denz.portable.ui.ImportStage
import dk.rohden.denz.portable.ui.ImportUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@RunWith(ParameterizedRobolectricTestRunner::class)
class ImportScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    // A still picture of the spinner would never come to rest, so reading is left to the screen tests.
    @Test
    fun everyRefusalMatchesItsGoldenAndIsAccessible() {
        val refusals =
            mapOf(
                "CannotOpen" to PortableError.CannotOpen,
                "TooLarge" to PortableError.TooLarge,
                "NotDenz" to PortableError.NotDenz,
                "Damaged" to PortableError.Damaged,
                "Invalid" to PortableError.Invalid(InvalidCategory.REFERENCE),
                "NewerVersion" to PortableError.NewerVersion,
                "Unsupported" to PortableError.UnsupportedUnit(UnitType.EXERCISE_BLOCK),
            )
        var uiState by mutableStateOf(ImportUiState())
        rule.setContent { MatrixHost { ProvideRegionalSettings { ImportScreen(uiState, ImportActions()) } } }

        for ((name, error) in refusals) {
            uiState = ImportUiState(ImportStage.Refused(error))

            rule.checkAccessibility()
            rule.captureMatrixScreenshot("Import$name", case)
        }
    }

    @Test
    fun thePreviewAndTheDoneImportMatchTheirGoldensAndAreAccessible() {
        val preview =
            ImportPreview(
                name = "Incline Dumbbell Chest Press",
                typeLabel = R.string.import_type_exercise,
                icon = ExerciseIcon.REPS_WEIGHT,
                credit = null,
                adds =
                    listOf(
                        ItemCount(R.plurals.import_count_muscle_group, 2),
                        ItemCount(R.plurals.import_count_exercise, 1),
                    ),
                uses =
                    listOf(
                        ItemCount(R.plurals.import_count_equipment, 1),
                        ItemCount(R.plurals.import_count_variation, 1),
                    ),
            )
        val stages =
            mapOf(
                "Preview" to ImportUiState(ImportStage.Preview(preview)),
                "Done" to
                    ImportUiState(
                        ImportStage.Done(preview.name, "id"),
                        UndoPrompt(1, R.string.import_done, preview.name),
                    ),
                "UndoFailed" to ImportUiState(ImportStage.Done(preview.name, "id", undoFailed = true)),
            )
        var uiState by mutableStateOf(ImportUiState())
        rule.setContent { MatrixHost { ProvideRegionalSettings { ImportScreen(uiState, ImportActions()) } } }

        for ((name, state) in stages) {
            uiState = state

            rule.checkAccessibility()
            rule.captureMatrixScreenshot("Import$name", case)
        }
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
