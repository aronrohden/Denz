package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What a row opens stays open when the row leaves the list's sight, as it does when the tap brings the bars back. */
@RunWith(RobolectricTestRunner::class)
class KeepListItemTest {
    @get:Rule
    val rule = createComposeRule()

    private var listHeight by mutableStateOf(400.dp)

    /** A list whose last row, [row], is out of sight once the list gets lower. */
    private fun show(row: @Composable () -> Unit) {
        rule.setContent {
            LazyColumn(Modifier.fillMaxWidth().height(listHeight), rememberLazyListState()) {
                items(3) { Box(Modifier.height(80.dp)) { Text("Row $it") } }
                item { row() }
            }
        }
    }

    private fun leaveSight() {
        listHeight = 100.dp
        rule.waitForIdle()
        rule.onNodeWithText("Row 2").assertDoesNotExist()
    }

    @Test
    fun theNumberDialogOfAStepperStaysOpen() {
        show { IntStepper("Pairs", value = 2, min = 1, max = 9, valueText = "2 pairs", onValueChange = {}) }
        rule.onNodeWithContentDescription("Pairs").performClick()
        leaveSight()

        rule.onNodeWithText("Cancel").assertIsDisplayed().performClick()

        rule.onNodeWithText("Cancel").assertDoesNotExist()
        rule.onNodeWithContentDescription("Pairs").assertDoesNotExist()
    }

    @Test
    fun theTimeDialogOfAStepperStaysOpen() {
        show {
            DurationStepper(
                label = "Cooldown",
                value = 2,
                min = 1,
                max = 9,
                valueText = "2 h",
                spokenValue = "2 hours",
                onValueChange = {},
            )
        }
        rule.onNodeWithContentDescription("Cooldown").performClick()
        leaveSight()

        rule.onNodeWithText("Cancel").assertIsDisplayed()
    }

    @Test
    fun theMenuOfARowStaysOpen() {
        show { ItemMenu("Actions", listOf(OverflowAction("Duplicate") {})) }
        rule.onNodeWithContentDescription("Actions").performClick()
        leaveSight()

        rule.onNodeWithText("Duplicate").assertIsDisplayed()
    }
}
