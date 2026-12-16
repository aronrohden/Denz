package dk.rohden.denz.navigation

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import assertk.assertThat
import assertk.assertions.isSameInstanceAs
import dk.rohden.denz.MainActivity
import dk.rohden.denz.R
import dk.rohden.denz.testing.screenTitle
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WarmStartTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun returningFromRecentsShowsPlanInTheSameActivityWithoutStartingOver() {
        rule.navigationItem(R.string.plan_title).performClick()
        val activityBefore = rule.activity

        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        assertThat(rule.activity).isSameInstanceAs(activityBefore)
        rule.screenTitle(R.string.plan_title).assertIsDisplayed()
        rule.navigationItem(R.string.plan_title).assertIsSelected()
    }
}
