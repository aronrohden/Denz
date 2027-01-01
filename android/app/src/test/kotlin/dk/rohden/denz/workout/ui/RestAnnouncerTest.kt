package dk.rohden.denz.workout.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.SetValues
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class RestAnnouncerTest {
    @get:Rule
    val rule = createComposeRule()

    private val resting =
        RestModel(
            RestTimer("t", "w", "s", Instant.EPOCH, Instant.EPOCH.plusSeconds(90), 90),
            RestNext("Squat", 2, 3, SetValues(), assisted = false),
        )

    private fun announcement() =
        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion), useUnmergedTree = true)

    @Test
    fun theEndOfARestThatWasSeenRunningIsAnnounced() {
        var rest by mutableStateOf<RestModel?>(resting)
        rule.setContent { RestAnnouncer(rest) }
        rule.waitForIdle()

        rest = null

        announcement().assertContentDescriptionEquals("Rest over")
    }

    @Test
    fun aRestThatEndedWhileDenzWasClosedIsNotAnnouncedOnReopening() {
        // Not a state, so that the composition that saw it running never sees it end.
        var rest: RestModel? = resting
        val restoration = StateRestorationTester(rule)
        restoration.setContent { RestAnnouncer(rest) }
        rule.waitForIdle()

        rest = null
        restoration.emulateSavedInstanceStateRestore()
        rule.waitForIdle()

        assertDoesNotSayItIsOver()
    }

    private fun assertDoesNotSayItIsOver() {
        val config = announcement().fetchSemanticsNode().config
        check(SemanticsProperties.ContentDescription !in config) { config.toString() }
    }
}
