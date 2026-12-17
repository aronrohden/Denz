package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.designsystem.theme.DenzTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class PlaceholderListTouchAreaTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theListSpansTheFullWidthSoDraggingBesideTheTextStillScrolls() {
        rule.setContent {
            DenzTheme {
                Box(Modifier.fillMaxSize()) { PlaceholderList(notice = "Notice", contentPadding = PaddingValues()) }
            }
        }

        val list = rule.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot

        assertThat(list.width).isEqualTo(root.width)
    }
}
