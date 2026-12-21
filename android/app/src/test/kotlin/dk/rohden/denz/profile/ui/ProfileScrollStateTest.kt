package dk.rohden.denz.profile.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import dk.rohden.denz.MainActivity
import dk.rohden.denz.R
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.FakeProfileUser
import dk.rohden.denz.testing.showApp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val ACCOUNT_AND_SYNC_ITEM = 1

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h360dp")
class ProfileScrollStateTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun accountAndSyncKeepsItsPositionAcrossSwitchingToHomeAndBack() {
        rule.showApp(profileUser = FakeProfileUser("Aron"))
        val scrolledTop = rule.scrollProfileToAccountAndSync()

        rule.navigationItem(R.string.home_title).performClick()
        rule.navigationItem(R.string.profile_title).performClick()

        rule.onNodeWithText("Account & sync").assertIsDisplayed()
        assertThat(rule.accountAndSyncTop()).isEqualTo(scrolledTop)
    }

    @Test
    fun accountAndSyncKeepsItsPositionAfterProcessDeath() {
        val restoration = StateRestorationTester(rule)
        rule.showApp(setContent = restoration::setContent, profileUser = FakeProfileUser("Aron"))
        val scrolledTop = rule.scrollProfileToAccountAndSync()

        restoration.emulateSavedInstanceStateRestore()

        rule.navigationItem(R.string.profile_title).assertIsSelected()
        rule.onNodeWithText("Account & sync").assertIsDisplayed()
        assertThat(rule.accountAndSyncTop()).isEqualTo(scrolledTop)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h360dp")
class ProfileConfigurationChangeScrollTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun accountAndSyncKeepsItsPositionAcrossAConfigurationChange() {
        rule.scrollProfileToAccountAndSync()
        val scrolledTop = rule.accountAndSyncTop()

        RuntimeEnvironment.setQualifiers("+da")
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()

        rule.onNodeWithText("Account & sync").assertIsDisplayed()
        assertThat(rule.accountAndSyncTop()).isEqualTo(scrolledTop)
    }
}

private fun androidx.compose.ui.test.junit4.ComposeTestRule.scrollProfileToAccountAndSync(): Float {
    navigationItem(R.string.profile_title).performClick()
    val unscrolledTop = accountAndSyncTop()
    onNodeWithTag(PROFILE_CONTENT_TAG).performScrollToIndex(ACCOUNT_AND_SYNC_ITEM)
    waitForIdle()
    onNodeWithText("Account & sync").assertIsDisplayed()
    assertThat(accountAndSyncTop() < unscrolledTop).isTrue()
    return accountAndSyncTop()
}

private fun androidx.compose.ui.test.junit4.ComposeTestRule.accountAndSyncTop(): Float =
    onNodeWithText("Account & sync").fetchSemanticsNode().boundsInRoot.top
