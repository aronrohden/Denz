package dk.rohden.denz.auth

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dagger.Module
import dagger.Provides
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import dk.rohden.denz.MainActivity
import dk.rohden.denz.auth.data.AuthClient
import dk.rohden.denz.auth.data.MeApi
import dk.rohden.denz.auth.data.MeResponse
import dk.rohden.denz.auth.ui.ACCOUNT_PROGRESS_TAG
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.di.AuthModule
import dk.rohden.denz.testing.ACCOUNT_ID
import dk.rohden.denz.testing.FakeAuthClient
import dk.rohden.denz.testing.FakeMeApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import javax.inject.Inject
import javax.inject.Singleton

/** Profile, the real repository and the real storage, with the sign-in service and the API replaced. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h891dp")
class SignInFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    @Inject
    lateinit var authClient: AuthClient

    @Inject
    lateinit var meApi: MeApi

    @Inject
    lateinit var localUser: LocalUserRepository

    @Inject
    lateinit var devicePreferences: DataStore<Preferences>

    private val auth get() = authClient as FakeAuthClient
    private val me get() = meApi as FakeMeApi

    @Before
    fun goOnline() {
        hiltRule.inject()
        val connectivity =
            ApplicationProvider.getApplicationContext<Context>().getSystemService(ConnectivityManager::class.java)
        val capabilities = ShadowNetworkCapabilities.newInstance()
        shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(connectivity).setNetworkCapabilities(connectivity.activeNetwork, capabilities)
        runBlocking(Dispatchers.IO) { localUser.ensureLocalUser() }
    }

    // The DataStore lives as long as the test process.
    @After
    fun clearStoredState() {
        runBlocking(Dispatchers.IO) { devicePreferences.edit { it.clear() } }
    }

    @Test
    fun usingTheAppSignedOutCallsNeitherSignInNorTheApi() {
        rule.onNodeWithText("Plan").performClick()
        openProfile()

        assertThat(auth.signIns).isEmpty()
        assertThat(me.bearers).isEmpty()
    }

    @Test
    fun signInShowsProgressThroughARecreationWhileTheRestStaysUsable() {
        val answer = CompletableDeferred<MeResponse>()
        me.answer = { answer.await() }
        openProfile()

        rule.onNodeWithText("Sign in").performClick()
        await("Signing in…")
        rule.activityRule.scenario.recreate()

        await("Signing in…")
        rule.onNodeWithTag(ACCOUNT_PROGRESS_TAG).assertExists()
        rule.onNodeWithText("Home").performClick()
        rule.onNodeWithText("Placeholder: Home", substring = true).assertExists()
        rule.onNodeWithText("Plan").performClick()
        rule.onNodeWithText("Placeholder: Plan", substring = true).assertExists()
        rule.onNodeWithText("Profile").performClick()

        answer.complete(MeResponse(ACCOUNT_ID, hasCloudData = false))
        await("Signed in")
        rule.onNodeWithText("aron@example.com").assertExists()
        assertThat(auth.signIns.size).isEqualTo(1)
        assertThat(me.bearers).containsExactly("Bearer token-interactive")
    }

    @Test
    fun theConflictPromptSurvivesARecreationAndCloudDataReplacesTheName() {
        runBlocking(Dispatchers.IO) { localUser.setDisplayName("Aron") }
        me.answer = { MeResponse(ACCOUNT_ID, hasCloudData = true) }
        openProfile()

        rule.onNodeWithText("Sign in").performClick()
        await("This account already has cloud data")
        rule.activityRule.scenario.recreate()
        await("This account already has cloud data")

        rule.onNodeWithText("Use my cloud data (local data will be lost)").performClick()

        await("Signed in")
        await("Add your name")
        assertThat(runBlocking(Dispatchers.IO) { localUser.observe().first()?.displayName }).isNull()
    }

    private fun openProfile() {
        rule.onNodeWithText("Profile").performClick()
        await("Sign in")
    }

    private fun await(text: String) {
        rule.waitUntil(WAIT_MILLIS) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private companion object {
        const val WAIT_MILLIS = 10_000L
    }
}

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [AuthModule::class])
object FakeAuthModule {
    @Provides
    @Singleton
    fun provideAuthClient(): AuthClient = FakeAuthClient()

    @Provides
    @Singleton
    fun provideMeApi(): MeApi = FakeMeApi()
}
