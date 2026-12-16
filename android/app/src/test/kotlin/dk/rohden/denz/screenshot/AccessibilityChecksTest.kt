package dk.rohden.denz.screenshot

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import assertk.assertFailure
import assertk.assertions.messageContains
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AccessibilityChecksTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun aClickableIconWithoutALabelFailsTheAccessibilityCheck() {
        rule.setContent {
            Box(Modifier.size(48.dp).background(Color.Black).clickable {})
        }

        assertFailure { rule.checkAccessibility() }.messageContains("SpeakableTextPresentCheck")
    }

    @Test
    fun aTouchTargetSmallerThan48DpFailsTheAccessibilityCheck() {
        rule.setContent {
            Box(
                Modifier
                    .size(24.dp)
                    .background(Color.Black)
                    .clickable {}
                    .semantics { contentDescription = "Tiny" },
            )
        }

        assertFailure { rule.checkAccessibility() }.messageContains("TouchTargetSizeCheck")
    }

    @Test
    fun textWithLowContrastAgainstItsBackgroundFailsTheAccessibilityCheck() {
        rule.setContent {
            Box(Modifier.background(Color(0xFFEEEEEE))) { Text("Hard to read", color = Color(0xFFE0E0E0)) }
        }

        assertFailure { rule.checkAccessibility() }.messageContains("TextContrastCheck")
    }

    @Test
    fun aLabelledFullSizeTargetWithReadableTextPassesTheAccessibilityCheck() {
        rule.setContent {
            Box(
                Modifier
                    .size(48.dp)
                    .background(Color.White)
                    .clickable {}
                    .semantics { contentDescription = "Add" },
            ) {
                Text("Add", color = Color.Black)
            }
        }

        rule.checkAccessibility()
    }
}
