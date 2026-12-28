package dk.rohden.denz.recovery.ui

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import dk.rohden.denz.designsystem.theme.DenzTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h891dp")
class RecoveryWarningPillTest {
    @get:Rule
    val rule = createComposeRule()

    @After
    fun resetFontScale() {
        RuntimeEnvironment.setFontScale(1f)
    }

    @Test
    fun recoveryPillShowsWarningTextAndAnAccessibleLargeTapTargetAtDoubleFontScale() {
        RuntimeEnvironment.setFontScale(2f)
        val description = "Recovery warning: Chest, 24 of 48 hours, and 1 more"
        rule.setContent {
            DenzTheme {
                RecoveryWarningPill(RecoveryPillModel("Chest", 24, 48, furtherGroups = 1))
            }
        }

        rule.onNodeWithText("Chest 24h/48h +1").assertIsDisplayed()
        rule
            .onNode(hasContentDescription(description) and hasClickAction())
            .assertIsDisplayed()
            .assertHasClickAction()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
    }
}
