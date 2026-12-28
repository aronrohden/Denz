package dk.rohden.denz.programs.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performTextReplacement
import dk.rohden.denz.R
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TypedNameFieldTest {
    @get:Rule
    val rule = createComposeRule()

    // The reset of a rejected name can be shown before the stored name is back in place of the typed one.
    @Test
    fun afterAResetTheFieldFollowsTheStoredNameEvenWhenThatArrivesLater() {
        var value by mutableStateOf("My split")
        var resets by mutableIntStateOf(0)
        rule.setContent {
            TypedNameField(R.string.program_name, value, resets, error = null, onValueChange = { value = it })
        }
        rule.onNode(hasSetTextAction()).performTextReplacement("Renamed")

        resets++
        rule.waitForIdle()
        value = "My split"

        rule.onNode(hasSetTextAction()).assertTextContains("My split")
    }
}
