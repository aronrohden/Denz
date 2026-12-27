package dk.rohden.denz.portable.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.portable.InvalidCategory
import dk.rohden.denz.domain.portable.PortableError
import dk.rohden.denz.domain.portable.UnitType
import dk.rohden.denz.portable.data.GymLine
import dk.rohden.denz.portable.data.ItemCount
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ImportScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private var uiState by mutableStateOf(ImportUiState())
    private var closed = 0
    private var imported = 0
    private val opened = mutableListOf<String>()
    private val undone = mutableListOf<Long>()

    private val preview =
        ImportPreview(
            name = "Landmine Press",
            typeLabel = R.string.import_type_exercise,
            icon = ExerciseIcon.REPS_WEIGHT,
            credit = null,
            adds =
                listOf(
                    ItemCount(R.plurals.import_count_muscle_group, 1),
                    ItemCount(R.plurals.import_count_exercise, 1),
                ),
            uses = listOf(ItemCount(R.plurals.import_count_equipment, 2)),
        )

    private fun show(
        stage: ImportStage,
        undoPrompt: UndoPrompt? = null,
    ) {
        uiState = ImportUiState(stage, undoPrompt)
        val actions =
            ImportActions(
                onClose = { closed++ },
                onImport = { imported++ },
                onOpen = { opened += it },
                onUndo = { undone += it },
            )
        rule.setContent { DenzTheme { ProvideRegionalSettings { ImportScreen(uiState, actions) } } }
    }

    // The screen's title says the same.
    private fun importButton() = rule.onNode(hasText(string(R.string.import_action)) and hasClickAction())

    @Test
    fun thePreviewOfAGymSaysItsNameAndHowManyEquipmentTypesItHas() {
        show(ImportStage.Preview(gymPreview(GymLine("Home", 8))))

        rule.onNodeWithText("adds gym 'Home' with 8 equipment types").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.import_type_gym)).assertIsDisplayed()
        uiState = ImportUiState(ImportStage.Preview(gymPreview(GymLine("Home", 1))))
        rule.onNodeWithText("adds gym 'Home' with 1 equipment type").assertIsDisplayed()
        uiState = ImportUiState(ImportStage.Preview(gymPreview(GymLine("Home", null))))
        rule.onNodeWithText("adds gym 'Home' with everything available").assertIsDisplayed()
    }

    private fun gymPreview(line: GymLine) =
        ImportPreview(
            name = line.name,
            typeLabel = R.string.import_type_gym,
            icon = null,
            credit = null,
            adds = listOf(line),
            uses = emptyList(),
        )

    @Test
    fun everyRefusalSaysItsReason() {
        val messages =
            mapOf(
                PortableError.CannotOpen to "Denz can't open this file.",
                PortableError.TooLarge to "This file is too large to import.",
                PortableError.NotDenz to "This is not a Denz file.",
                PortableError.Damaged to "This file is damaged or incomplete.",
                PortableError.NewerVersion to
                    "This file was made with a newer version of Denz. Update the app to import it.",
                PortableError.Invalid(InvalidCategory.STRUCTURE) to
                    "This file is not valid: it does not follow the Denz file format.",
                PortableError.Invalid(InvalidCategory.REFERENCE) to
                    "This file is not valid: an item refers to something the file does not hold correctly.",
                PortableError.Invalid(InvalidCategory.CODE) to
                    "This file is not valid: it has a value Denz does not know.",
                PortableError.Invalid(InvalidCategory.RANGE) to "This file is not valid: a value is out of range.",
                PortableError.Invalid(InvalidCategory.TEXT) to
                    "This file is not valid: a name or text in it is not allowed.",
                PortableError.UnsupportedUnit(UnitType.EXERCISE_BLOCK) to
                    "Exercise blocks can't be imported in this version of Denz.",
                PortableError.UnsupportedUnit(UnitType.SESSION) to
                    "Sessions can't be imported in this version of Denz.",
                PortableError.UnsupportedUnit(UnitType.ROUTINE) to
                    "Routines can't be imported in this version of Denz.",
                PortableError.UnsupportedUnit(UnitType.PROGRAM) to
                    "Programs can't be imported in this version of Denz.",
                PortableError.UnsupportedUnit(UnitType.GYM) to "Gyms can't be imported in this version of Denz.",
                PortableError.SaveFailed to "The import failed. Nothing was saved.",
            )
        show(ImportStage.Reading())

        for ((error, message) in messages) {
            uiState = ImportUiState(ImportStage.Refused(error))

            rule.onNodeWithText(message).assertIsDisplayed()
            rule.onNodeWithContentDescription(string(R.string.import_refused)).assertIsDisplayed()
        }
    }

    @Test
    fun readingShowsProgressOnlyWhenItTakesAWhileAndCanBeCancelled() {
        show(ImportStage.Reading())
        rule.onNodeWithText(string(R.string.import_reading)).assertDoesNotExist()

        uiState = ImportUiState(ImportStage.Reading(showsProgress = true))
        rule.onNodeWithText(string(R.string.import_reading)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.action_cancel)).performClick()

        assertThat(closed).isEqualTo(1)
    }

    @Test
    fun aRefusedFileIsClosedFromTheBottomOrTheTop() {
        show(ImportStage.Refused(PortableError.NotDenz))

        rule.onNodeWithText(string(R.string.action_close)).performClick()
        rule.onNodeWithContentDescription(string(R.string.import_close)).performClick()

        assertThat(closed).isEqualTo(2)
    }

    @Test
    fun thePreviewCountsWhatIsAddedAndUsedAndOffersImportAndCancel() {
        show(ImportStage.Preview(preview))

        rule.onNodeWithText("Landmine Press").assertIsDisplayed()
        rule.onNodeWithText("Exercise").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.import_adds)).assert(isHeading())
        rule.onNodeWithText("1 muscle group").assertIsDisplayed()
        rule.onNodeWithText("1 exercise").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.import_uses)).assert(isHeading())
        rule.onNodeWithText("2 equipment types").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.import_content_changed)).assertDoesNotExist()
        rule.onNodeWithText("By", substring = true).assertDoesNotExist()

        importButton().performClick()
        rule.onNodeWithText(string(R.string.action_cancel)).performClick()

        assertThat(imported to closed).isEqualTo(1 to 1)
    }

    @Test
    fun textFromAFileIsPlainAndOpensNothing() {
        show(ImportStage.Preview(preview.copy(name = "https://example.com/[x](y)", credit = "https://ana.example")))

        rule.onNodeWithText("https://example.com/[x](y)", substring = true).assertHasNoClickAction()
        rule.onNodeWithText("By https://ana.example", substring = true).assertHasNoClickAction()
    }

    @Test
    fun aPreviewOfChangedDataSaysSo() {
        show(ImportStage.Preview(preview, contentChanged = true))

        rule.onNodeWithText(string(R.string.import_content_changed)).assertIsDisplayed()
        importButton().assertIsEnabled()
    }

    @Test
    fun whileSavingNothingCanBeImportedOrCancelled() {
        show(ImportStage.Saving(preview, showsProgress = true))

        rule.onNodeWithText(string(R.string.import_saving)).assertIsDisplayed()
        importButton().assertIsNotEnabled()
        rule.onNodeWithText(string(R.string.action_cancel)).assertDoesNotExist()
    }

    @Test
    fun aDoneImportCanBeOpenedClosedOrUndone() {
        show(
            ImportStage.Done("Landmine Press", "new-id"),
            UndoPrompt(1, R.string.import_done, "Landmine Press"),
        )

        rule.onAllNodesWithText("Imported Landmine Press").assertCountEquals(2)
        rule.onNodeWithText(string(R.string.action_open)).performClick()
        rule.onNodeWithText(string(R.string.action_done)).performClick()
        rule.onNodeWithText(string(R.string.action_undo)).performClick()
        rule.waitForIdle()

        assertThat(opened).containsExactly("new-id")
        assertThat(closed).isEqualTo(1)
        assertThat(undone).containsExactly(1L)
    }

    @Test
    fun anUndoneImportCanOnlyBeClosed() {
        show(ImportStage.Done("Landmine Press", "new-id", undone = true))

        rule.onNodeWithText(string(R.string.import_undone)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.action_open)).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.action_done)).assertIsDisplayed()
    }

    @Test
    fun aFailedUndoSaysSoInPlainWords() {
        show(ImportStage.Done("Landmine Press", "exercise", undoFailed = true))

        rule
            .onNodeWithText("The import could not be undone. Everything imported is still here.")
            .assertIsDisplayed()
        rule.onNodeWithText(string(R.string.action_open)).assertIsEnabled()
        rule.onNodeWithText("Imported Landmine Press").assertDoesNotExist()
    }
}
