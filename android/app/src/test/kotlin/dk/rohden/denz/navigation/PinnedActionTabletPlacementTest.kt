package dk.rohden.denz.navigation

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThanOrEqualTo
import dk.rohden.denz.designsystem.PinnedActionBar
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w1280dp-h800dp")
class PinnedActionTabletPlacementTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theActionSitsAtTheBottomOfTheContentAreaNotUnderTheRail() {
        rule.setContent {
            BarsFixture(
                pinnedActions = { PinnedActionBar(Modifier.testTag(PINNED)) { Button(onClick = {}) { Text("Save") } } },
            ) {}
        }

        val railRight = rule.navigationItems().fetchSemanticsNodes().maxOf { it.boundsInRoot.right }
        val pinned = rule.onNodeWithTag(PINNED).fetchSemanticsNode().boundsInRoot
        val rootBottom =
            rule
                .onRoot()
                .fetchSemanticsNode()
                .boundsInRoot.bottom

        assertThat(rule.navigationLayout()).isEqualTo(NavigationLayout.Rail)
        assertThat(pinned.left).isGreaterThanOrEqualTo(railRight)
        assertThat(pinned.bottom).isEqualTo(rootBottom)
    }

    private companion object {
        const val PINNED = "pinned"
    }
}
