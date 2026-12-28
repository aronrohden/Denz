package dk.rohden.denz.programs.ui

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DeferredItemMenu
import dk.rohden.denz.designsystem.OverflowAction
import dk.rohden.denz.designsystem.RegionalSettings
import dk.rohden.denz.testing.string
import dk.rohden.denz.testing.testWording
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneOffset
import java.util.Locale

/** What the rows of the program and block screens show, and when it is made. */
@RunWith(RobolectricTestRunner::class)
class ProgramRowContentTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theWordsOfASessionAreMadeWithTheState() {
        val session = SessionItem("s", 2, "Push", 420, 4, 45, false, false, true, false)
        val regional = RegionalSettings.resolve(Locale.US, is24Hour = true, ZoneOffset.UTC)

        val texts = testWording().of(1, session, regional)

        assertThat(texts.title).isEqualTo(string(R.string.program_session_timed, "Push", "07:00"))
        val details = string(R.string.program_joined, "4 exercises", string(R.string.program_estimate, 45))
        assertThat(texts.details).isEqualTo(details)
        val spoken = string(R.string.program_session_timed, "Push, Day 1", "07:00")
        assertThat(texts.description).isEqualTo("$spoken, $details")
    }

    @Test
    fun theActionsOfAMenuAreMadeOnlyWhenItIsOpened() {
        var made = 0
        rule.setContent {
            DeferredItemMenu("Actions") {
                made++
                listOf(OverflowAction("Delete") {})
            }
        }
        rule.waitForIdle()
        assertThat(made).isEqualTo(0)

        rule.onNodeWithContentDescription("Actions").performClick()

        rule.onNodeWithText("Delete").assertExists()
    }

    @Test
    fun thePreviewOfABlockShowsSetsOfAnUnknownKind() {
        val unknown = SetRowItem("odd", 1, false, emptyList(), 90, followsExercise = true, canRemove = false)
        rule.setContent {
            BlockEditorScreen(
                BlockEditorUiState(loaded = true, readOnly = true, blockId = "b", unknown = listOf(unknown)),
                BlockEditorNavigation(),
                ProgramCallbacks(),
                exerciseTitle = { Text(it.full) },
                conventionLabel = { "" },
            )
        }

        rule.onNodeWithText(string(R.string.program_set_number, 1)).assertExists()
    }
}
