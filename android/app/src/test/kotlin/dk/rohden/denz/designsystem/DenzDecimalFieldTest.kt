package dk.rohden.denz.designsystem

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.math.BigDecimal
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class DenzDecimalFieldTest {
    @get:Rule
    val rule = createComposeRule()

    private val committed = mutableListOf<BigDecimal>()

    private fun showField(
        locale: Locale,
        maxFractionDigits: Int = 2,
    ) {
        rule.setContent {
            var text by remember { mutableStateOf("") }
            DenzTheme {
                DenzDecimalField(
                    text = text,
                    onTextChange = { text = it },
                    onValueCommit = { committed += it },
                    label = "Weight",
                    locale = locale,
                    range = BigDecimal("0")..BigDecimal("999"),
                    maxFractionDigits = maxFractionDigits,
                )
            }
        }
    }

    @Test
    fun usCommaInputShowsAnInlineErrorAndCommitsNothing() {
        showField(Locale.forLanguageTag("en-US"))

        rule.onNode(hasSetTextAction()).performTextReplacement("62,5")

        rule.onNodeWithText(string(R.string.decimal_error_malformed)).assertIsDisplayed()
        assertThat(committed).isEmpty()
    }

    @Test
    fun danishCommaInputCommitsTheValueWithoutAnError() {
        showField(Locale.forLanguageTag("da-DK"))

        rule.onNode(hasSetTextAction()).performTextReplacement("62,5")

        assertThat(committed.map { it.toPlainString() }).containsExactly("62.5")
        rule.onNodeWithText(string(R.string.decimal_error_malformed)).assertDoesNotExist()
    }

    @Test
    fun outOfRangeInputShowsTheAllowedRangeAndCommitsNothing() {
        showField(Locale.forLanguageTag("en-US"))

        rule.onNode(hasSetTextAction()).performTextReplacement("1000")

        rule.onNodeWithText("Enter a value from 0 to 999").assertIsDisplayed()
        assertThat(committed).isEmpty()
    }

    @Test
    fun tooPreciseInputShowsTheAllowedPrecisionAndCommitsNothing() {
        showField(Locale.forLanguageTag("en-US"))

        rule.onNode(hasSetTextAction()).performTextReplacement("2.555")

        rule.onNodeWithText("Use at most 2 decimal places").assertIsDisplayed()
        assertThat(committed).isEmpty()
    }

    @Test
    fun oversizedInputIsNotCappedAndShowsTheTooLongError() {
        showField(Locale.forLanguageTag("en-US"))
        val oversized = "1".repeat(33)

        rule.onNode(hasSetTextAction()).performTextReplacement(oversized)

        rule.onNodeWithText("Value is too long").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).assert(hasText(oversized))
        assertThat(committed).isEmpty()
    }

    @Test
    fun fieldIsLabelledForTalkBackAndMeetsTheTouchTarget() {
        showField(Locale.forLanguageTag("en-US"))

        rule
            .onNode(hasSetTextAction())
            .assert(hasText("Weight"))
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
    }

    @Test
    fun errorStaysVisibleAt85PercentFontScale() {
        RuntimeEnvironment.setFontScale(0.85f)
        showField(Locale.forLanguageTag("en-US"))

        rule.onNode(hasSetTextAction()).performTextReplacement("62,5")

        rule.onNodeWithText(string(R.string.decimal_error_malformed)).assertIsDisplayed()
    }

    @Test
    fun errorStaysVisibleAt200PercentFontScale() {
        RuntimeEnvironment.setFontScale(2.0f)
        showField(Locale.forLanguageTag("en-US"))

        rule.onNode(hasSetTextAction()).performTextReplacement("62,5")

        rule.onNodeWithText(string(R.string.decimal_error_malformed)).assertIsDisplayed()
    }
}
