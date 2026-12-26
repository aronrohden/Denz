package dk.rohden.denz.portable.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.portable.InvalidCategory
import dk.rohden.denz.domain.portable.PortableError
import dk.rohden.denz.domain.portable.UnitType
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

    private fun show(stage: ImportStage) {
        uiState = ImportUiState(stage)
        rule.setContent { DenzTheme { ImportScreen(uiState, onClose = { closed++ }) } }
    }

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
    fun textFromAFileIsPlainAndOpensNothing() {
        show(ImportStage.Accepted("https://example.com/[x](y)"))

        rule.onNodeWithText("https://example.com/[x](y)").assertIsDisplayed().assertHasNoClickAction()
    }
}
