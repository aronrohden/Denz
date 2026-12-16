package dk.rohden.denz.screenshot

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import assertk.all
import assertk.assertFailure
import assertk.assertions.matchesPredicate
import assertk.assertions.messageContains
import assertk.assertions.single
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AccessibilityChecksTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun aClickableIconWithoutALabelFailsTheAccessibilityCheckAndIsIdentified() {
        rule.setContent {
            Row {
                Box(
                    Modifier
                        .size(48.dp)
                        .background(Color.Black)
                        .clickable {}
                        .semantics { contentDescription = "Add" },
                )
                Box(
                    Modifier
                        .size(48.dp)
                        .background(Color.Black)
                        .testTag(FAULTY)
                        .clickable {},
                )
            }
        }

        assertCheckFailsOnTheFaultyElement("SpeakableTextPresentCheck")
    }

    @Test
    fun aTouchTargetSmallerThan48DpFailsTheAccessibilityCheckAndIsIdentified() {
        rule.setContent {
            Row {
                Box(
                    Modifier
                        .size(48.dp)
                        .background(Color.Black)
                        .clickable {}
                        .semantics { contentDescription = "Add" },
                )
                Box(
                    Modifier
                        .size(24.dp)
                        .background(Color.Black)
                        .testTag(FAULTY)
                        .clickable {}
                        .semantics { contentDescription = "Tiny" },
                )
            }
        }

        assertCheckFailsOnTheFaultyElement("TouchTargetSizeCheck")
    }

    @Test
    fun textWithLowContrastAgainstItsBackgroundFailsTheAccessibilityCheckAndIsIdentified() {
        rule.setContent {
            Column(Modifier.background(Color(0xFFEEEEEE))) {
                Text("Easy to read", color = Color.Black)
                Text("Hard to read", Modifier.testTag(FAULTY), color = Color(0xFFE0E0E0))
            }
        }

        assertCheckFailsOnTheFaultyElement("TextContrastCheck")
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

    private fun assertCheckFailsOnTheFaultyElement(checkName: String) {
        val faultyCentre = rule.onNodeWithTag(FAULTY).centre()

        assertFailure { rule.checkAccessibility() }.all {
            messageContains(checkName)
            transform { it.reportedElementBounds() }.single().matchesPredicate { faultyCentre in it }
        }
    }

    private fun SemanticsNodeInteraction.centre(): Offset = fetchSemanticsNode().boundsInWindow.center

    private fun Throwable.reportedElementBounds(): List<Rect> =
        REPORTED_BOUNDS
            .findAll(message.orEmpty())
            .map { match ->
                val (left, top, right, bottom) = match.destructured.toList().map(String::toFloat)
                Rect(left, top, right, bottom)
            }.toList()

    private companion object {
        val REPORTED_BOUNDS = Regex("""View with bounds: \[(\d+),(\d+)]\[(\d+),(\d+)]""")

        const val FAULTY = "faulty"
    }
}
