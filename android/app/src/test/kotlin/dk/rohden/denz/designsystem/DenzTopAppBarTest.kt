package dk.rohden.denz.designsystem

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DenzTopAppBarTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun actionsBeyondTheVisibleSlotsAreListedInTheOverflowMenuWithTextLabels() {
        rule.setContent {
            DenzTheme {
                DenzScaffold(
                    title = "Title",
                    actions =
                        listOf(
                            TopBarAction(DenzIcons.Search, "Search sample", onClick = {}),
                            TopBarAction(DenzIcons.Sort, "Sort sample", onClick = {}),
                            TopBarAction(DenzIcons.Delete, "Reset sample rows", onClick = {}),
                        ),
                ) { Text("Content") }
            }
        }

        rule.onNodeWithContentDescription("Search sample").assertIsDisplayed()
        rule.onNodeWithContentDescription("Sort sample").assertIsDisplayed()
        rule.onNodeWithText("Reset sample rows").assertDoesNotExist()
        rule.onNodeWithContentDescription(string(R.string.action_more_options)).performClick()
        rule.onNodeWithText("Reset sample rows").assertIsDisplayed().assertHasClickAction()
    }
}
