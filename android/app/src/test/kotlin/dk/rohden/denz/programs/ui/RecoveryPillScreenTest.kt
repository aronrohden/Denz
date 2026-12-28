package dk.rohden.denz.programs.ui

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h891dp")
class RecoveryPillScreenTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    @After
    fun resetFontScale() {
        RuntimeEnvironment.setFontScale(1f)
    }

    @Test
    fun programAndBlockRowsShowRecoveryWarningsAtDoubleFontScale() {
        RuntimeEnvironment.setFontScale(2f)
        data.seed()
        data.addChestExercise("press", "Chest Press")
        data.insert(programRow("p", "Strength"))
        data.insertPhases(phaseRow("phase", "p"))
        data.insertDays(dayRow("day-1", "p", "phase"), dayRow("day-2", "p", "phase", 1))
        data.insertSessions(
            sessionRow("upper", "p", "day-1", name = "Upper"),
            sessionRow("push", "p", "day-2", name = "Push"),
        )
        data.insertBlocks(
            blockRow("upper-block", "p", "upper", "press"),
            blockRow("push-block", "p", "push", "press"),
        )

        rule.openProgram(data, "Strength")

        val sessionPill = hasContentDescription("Recovery warning: Chest, 24 of 48 hours") and hasClickAction()
        rule.onNodeWithTag(PROGRAM_ITEMS_TAG).performScrollToNode(hasText("Push"))
        rule
            .onNode(sessionPill)
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)

        rule.onNode(hasText("Push") and hasClickAction()).performClick()
        rule.await(hasTestTag(SESSION_ITEMS_TAG))
        rule
            .onNode(sessionPill)
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
    }

    @Test
    fun programHeaderShowsAnAccessibleWarningCountAtDoubleFontScale() {
        RuntimeEnvironment.setFontScale(2f)
        rule.setContent {
            DenzTheme {
                GymSupportRow(gyms = emptyList(), recoveryCount = 2)
            }
        }

        rule.onNodeWithText("2 recovery warnings").assertIsDisplayed()
        rule
            .onNode(hasContentDescription("2 recovery warnings") and hasClickAction())
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
    }
}
