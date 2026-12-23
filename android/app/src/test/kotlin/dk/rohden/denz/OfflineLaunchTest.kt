package dk.rohden.denz

import android.content.Context
import android.net.ConnectivityManager
import android.provider.Settings
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.data.network.denzHttpClient
import dk.rohden.denz.profile.ui.PROFILE_HEADER_TAG
import dk.rohden.denz.testing.RecordedRequests
import dk.rohden.denz.testing.screenTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class OfflineLaunchTest {
    private lateinit var requests: RecordedRequests

    // Before the activity starts, so that every client built by the app is counted.
    @get:Rule(order = 0)
    val recorder =
        object : ExternalResource() {
            override fun before() {
                requests = RecordedRequests()
            }

            override fun after() = requests.close()
        }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun launchInAirplaneModeShowsHomeAndSendsNoRequest() {
        goOffline()

        rule.activityRule.scenario.recreate()

        rule.screenTitle(R.string.home_title).assertExists()
        assertThat(requests.uris).isEmpty()
    }

    @Test
    fun signedOutAndOfflineEveryEditIsKeptAndShownWithoutARequest() {
        goOffline()

        rule.onNodeWithText("Plan").performClick()
        rule.onNodeWithText("Profile").performClick()
        rule.waitUntil { rule.onAllNodesWithText("Sign in").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag(PROFILE_HEADER_TAG).performClick()
        rule
            .onNode(
                androidx.compose.ui.test
                    .hasSetTextAction(),
            ).performTextInput("Aron")
        rule
            .onNode(
                androidx.compose.ui.test
                    .hasSetTextAction(),
            ).performImeAction()
        rule.waitUntil { rule.onAllNodesWithText("Aron").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.waitUntil { rule.onAllNodesWithContentDescription("Weight unit, kg").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Weight unit, kg").performClick()
        rule.onNodeWithContentDescription("Weight unit, lb").performClick()
        rule.onNodeWithContentDescription("Theme, Dark").performClick()
        rule.waitForIdle()

        rule.waitUntil { rule.onAllNodesWithContentDescription("Weight unit, lb").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Navigate up").performClick()
        rule.onNodeWithText("Aron").assertExists()
        rule.onNodeWithText("Local only").assertExists()
        assertThat(requests.uris).isEmpty()
        // The theme is kept by a DataStore that lives as long as the test process.
        val application = rule.activity.application as DenzApplication
        runBlocking(Dispatchers.IO) { application.devicePreferencesRepository.setTheme(ThemePreference.SYSTEM) }
    }

    @Test
    fun theRecorderSeesARequestOfTheAppsClient() {
        val request = Request.Builder().url("https://denz.invalid/").build()

        runCatching { denzHttpClient().newCall(request).execute().close() }

        assertThat(requests.uris.map { it.host }.distinct()).isEqualTo(listOf("denz.invalid"))
    }

    private fun goOffline() {
        Settings.Global.putInt(rule.activity.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 1)
        shadowOf(rule.activity.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager)
            .setActiveNetworkInfo(null)
    }
}
