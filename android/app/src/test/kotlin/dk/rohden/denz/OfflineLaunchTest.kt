package dk.rohden.denz

import android.content.Context
import android.net.ConnectivityManager
import android.provider.Settings
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.data.network.denzHttpClient
import dk.rohden.denz.profile.ui.PROFILE_HEADER_TAG
import dk.rohden.denz.testing.RecordedRequests
import dk.rohden.denz.testing.screenTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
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
        // The editor opens once the stored name has been read, on a background thread.
        rule.waitUntil { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        rule
            .onNode(
                hasSetTextAction(),
            ).performTextInput("Aron")
        rule
            .onNode(
                hasSetTextAction(),
            ).performImeAction()
        rule.waitUntil { rule.onAllNodesWithText("Aron").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.waitUntil { rule.onAllNodesWithContentDescription("Weight unit, kg").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Weight unit, kg").performClick()
        rule.onNodeWithContentDescription("Weight unit, lb").performClick()
        rule.onNodeWithContentDescription("Theme, Dark").performClick()
        // The theme is stored once the platform reports it, which Robolectric only does when told to.
        val app = rule.activity.application as DenzApplication
        rule.waitUntil { app.themeApplier.appliedTheme.value == ThemePreference.DARK }
        RuntimeEnvironment.setQualifiers("+night")
        rule.waitForIdle()

        rule.waitUntil { rule.onAllNodesWithContentDescription("Weight unit, lb").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Navigate up").performClick()
        rule.onNodeWithText("Aron").assertExists()
        rule.onNodeWithText("Local only").assertExists()
        assertThat(requests.uris).isEmpty()
        assertEditsAreStored()
        // The theme is kept by a DataStore that lives as long as the test process.
        val application = rule.activity.application as DenzApplication
        runBlocking(Dispatchers.IO) { application.devicePreferencesRepository.setTheme(ThemePreference.SYSTEM) }
    }

    // The screens show an edit before it is stored, so this reads the files until the writes have landed.
    private fun assertEditsAreStored() {
        val database =
            Room.databaseBuilder(rule.activity, DenzDatabase::class.java, DenzDatabase.FILE_NAME).build()
        val device = (rule.activity.application as DenzApplication).devicePreferencesRepository
        val expected = Triple("Aron", "lb", ThemePreference.DARK)

        fun stored() =
            runBlocking(Dispatchers.IO) {
                Triple(
                    database.userProfileDao().findLive()?.displayName,
                    database.userPreferencesDao().findLive()?.weightUnit,
                    device.observe().first().theme,
                )
            }
        try {
            rule.waitUntil(STORE_WAIT_MILLIS) { stored() == expected }
            assertThat(stored()).isEqualTo(expected)
        } finally {
            database.close()
        }
    }

    @Test
    fun theRecorderSeesARequestOfTheAppsClient() {
        val request = Request.Builder().url("https://denz.invalid/").build()

        val call = runCatching { denzHttpClient().newCall(request).execute().close() }

        assertThat(call.isFailure).isTrue()

        assertThat(requests.uris.map { it.host }.distinct()).isEqualTo(listOf("denz.invalid"))
    }

    private fun goOffline() {
        Settings.Global.putInt(rule.activity.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 1)
        shadowOf(rule.activity.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager)
            .setActiveNetworkInfo(null)
    }

    private companion object {
        const val STORE_WAIT_MILLIS = 10_000L
    }
}
