package dk.rohden.denz.navigation

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import assertk.assertThat
import assertk.assertions.isGreaterThan
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.FitnessMeaning
import dk.rohden.denz.designsystem.PillDetail
import dk.rohden.denz.designsystem.StatusPill
import dk.rohden.denz.testing.screenTitle
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class PillTapWhileBarsHiddenTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun tappingAStatusPillWhileTheBarsAreHiddenOpensItsDetailAndBringsTheBarsBack() {
        rule.setContent {
            BarsFixture { padding ->
                LazyColumn(Modifier.testTag(CONTENT_TAG), contentPadding = padding) {
                    items(ROWS) {
                        StatusPill(
                            meaning = FitnessMeaning.ProgressOnTrack,
                            icon = DenzIcons.StatusProgress,
                            name = "Pill $it",
                            detail = PillDetail("Detail title", "Detail reason"),
                        )
                    }
                }
            }
        }
        rule.onNodeWithTag(CONTENT_TAG).performTouchInput { swipeUp() }
        rule.screenTitle(R.string.plan_title).assertIsNotDisplayed()
        val hiddenTitleTop = rule.screenTitle(R.string.plan_title).getBoundsInRoot().top
        rule.mainClock.autoAdvance = false

        val pills = rule.onAllNodesWithContentDescription("Pill", substring = true)
        pills[(0 until ROWS).first { pills[it].isDisplayed() }].performClick()
        rule.mainClock.advanceTimeBy(FRAMES_INTO_REVEAL * FRAME_MILLIS)

        rule.onNodeWithText("Detail reason").assertIsDisplayed()
        assertThat(rule.screenTitle(R.string.plan_title).getBoundsInRoot().top).isGreaterThan(hiddenTitleTop)
        rule.navigationItem(R.string.plan_title).assertIsDisplayed()
    }

    private companion object {
        const val CONTENT_TAG = "content"
        const val ROWS = 100
        const val FRAME_MILLIS = 16L
        const val FRAMES_INTO_REVEAL = 3
    }
}
