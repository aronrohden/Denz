package dk.rohden.denz.programs.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.isEmpty
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.insertLargeProgram
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class LargeProgramScreenTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private val spinner = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    // What the screen shows until the program is read: the bar, and nothing that waits.
    @Test
    fun aProgramThatIsStillLoadingShowsNoSpinner() {
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    ProgramScreen(
                        ProgramUiState(),
                        {},
                        ProgramCallbacks(),
                        todayInZone = { java.time.LocalDate.of(2026, 12, 29) },
                    )
                }
            }
        }

        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).assertIsDisplayed()
        assertThat(rule.onAllNodes(spinner).fetchSemanticsNodes()).isEmpty()
    }

    @Test
    fun everyDayOfALargeProgramIsReachedInOneListWithoutPagesOrLoading() {
        data.insertLargeProgram()
        rule.openProgram(data, "Large")
        (2..3).forEach {
            val header = isHeading() and hasText("Phase $it")
            rule.showItem(header)
            rule.onNode(header).performClick()
            rule.showItem(header)
            rule.await(header and hasStateDescription(string(R.string.program_phase_open)))
        }

        (1..3).forEach { phase ->
            (1..7).forEach { day ->
                (1..3).forEach { session ->
                    val name = hasText("P$phase D$day S$session")
                    rule.showItem(name)
                    rule.onNodeWithText("P$phase D$day S$session").assertIsDisplayed()
                }
                assertThat(rule.onAllNodes(spinner).fetchSemanticsNodes()).isEmpty()
            }
        }
    }
}
