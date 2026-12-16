package dk.rohden.denz.designsystem

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThanOrEqualTo
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.showKeyboard
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class PinnedActionBarTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun thePrimaryActionStaysVisibleAndTheLastItemScrollsFullyAboveIt() {
        rule.setContent {
            DenzTheme {
                DenzScaffold(
                    title = "Screen",
                    pinnedActions = {
                        PinnedActionBar(
                            Modifier.testTag(PINNED),
                        ) { Button(onClick = {}) { Text("Save") } }
                    },
                ) { padding ->
                    LazyColumn(contentPadding = padding) {
                        items(ITEM_COUNT) { Text("Item $it") }
                    }
                }
            }
        }

        rule.onNode(hasScrollAction()).performScrollToIndex(ITEM_COUNT - 1)

        rule.onNodeWithText("Save").assertIsDisplayed()
        val lastItemBottom =
            rule
                .onNodeWithText("Item ${ITEM_COUNT - 1}")
                .fetchSemanticsNode()
                .boundsInRoot.bottom
        val pinnedTop =
            rule
                .onNodeWithTag(PINNED)
                .fetchSemanticsNode()
                .boundsInRoot.top
        assertThat(lastItemBottom).isLessThanOrEqualTo(pinnedTop)
    }

    @Test
    fun thePinnedActionSitsDirectlyAboveTheKeyboard() {
        rule.setContent {
            DenzTheme {
                DenzScaffold(
                    title = "Screen",
                    pinnedActions = {
                        PinnedActionBar(
                            Modifier.testTag(PINNED),
                        ) { Button(onClick = {}) { Text("Save") } }
                    },
                ) { padding ->
                    TextField(value = "", onValueChange = {}, modifier = Modifier.padding(padding).testTag(FIELD))
                }
            }
        }
        val rootBottom =
            rule
                .onRoot()
                .fetchSemanticsNode()
                .boundsInRoot.bottom
        val keyboardHeight = KEYBOARD_HEIGHT_DP * rule.density.density

        rule.onNodeWithTag(FIELD).performClick()
        rule.showKeyboard(keyboardHeight.roundToInt())

        val pinnedBottom =
            rule
                .onNodeWithTag(PINNED)
                .fetchSemanticsNode()
                .boundsInRoot.bottom
        assertThat(pinnedBottom).isEqualTo(rootBottom - keyboardHeight)
    }

    private companion object {
        const val PINNED = "pinned"
        const val ITEM_COUNT = 60
        const val FIELD = "field"
        const val KEYBOARD_HEIGHT_DP = 300
    }
}
