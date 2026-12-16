package dk.rohden.denz

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.designsystem.DenzDecimalField
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.showApp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "da-rDK")
class EnglishOnlyTextTest {
    @get:Rule
    val rule = createComposeRule()

    private val locales get() =
        ApplicationProvider
            .getApplicationContext<Context>()
            .resources.configuration.locales

    @Test
    fun aDanishDeviceShowsEnglishScreenTitlesAndActionLabels() {
        assertThat(locales[0].language).isEqualTo("da")
        rule.showApp()

        rule.onNode(isHeading() and hasText("Home")).assertIsDisplayed()
        rule.onNodeWithText("Plan").assertIsDisplayed()
        rule.onNodeWithText("Profile").performClick()
        rule.onNodeWithContentDescription("Settings").assertIsDisplayed()
    }

    @Test
    fun aDanishDeviceShowsEnglishFormattedAndPluralInputMessages() {
        rule.setContent {
            var text by remember { mutableStateOf("") }
            DenzTheme {
                DenzDecimalField(
                    text = text,
                    onTextChange = { text = it },
                    onValueCommit = {},
                    label = "Weight",
                    locale = Locale.forLanguageTag("da-DK"),
                    range = BigDecimal("0")..BigDecimal("1000.5"),
                    maxFractionDigits = 1,
                )
            }
        }

        rule.onNode(hasSetTextAction()).performTextReplacement("2000")
        rule.onNodeWithText("Enter a value from 0 to 1.000,5").assertIsDisplayed()

        rule.onNode(hasSetTextAction()).performTextReplacement("2,55")
        rule.onNodeWithText("Use at most 1 decimal place").assertIsDisplayed()
    }
}
