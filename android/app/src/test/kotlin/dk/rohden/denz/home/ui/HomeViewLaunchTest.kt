package dk.rohden.denz.home.ui

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import dk.rohden.denz.MainActivity
import dk.rohden.denz.R
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class HomeViewLaunchTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    @Test
    fun rotatingTheDeviceKeepsProgress() {
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            toggle(R.string.home_view_progress).performClick()
            rule.waitForIdle()

            RuntimeEnvironment.setQualifiers("w800dp-h411dp-land")
            activity.recreate()

            toggle(R.string.home_view_progress).assertIsSelected()
        }
    }

    @Test
    fun launchingAgainAfterClosingTheAppOpensCurrent() {
        ActivityScenario.launch(MainActivity::class.java).use {
            toggle(R.string.home_view_progress).performClick()
            toggle(R.string.home_view_progress).assertIsSelected()
        }

        ActivityScenario.launch(MainActivity::class.java).use {
            toggle(R.string.home_view_current).assertIsSelected()
        }
    }

    private fun toggle(label: Int) = rule.onNode(isSelectable() and hasText(string(label)))
}
