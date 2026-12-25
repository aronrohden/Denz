package dk.rohden.denz.auth

import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ActivityScenario
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dk.rohden.denz.MainActivity
import dk.rohden.denz.auth.data.AccountLinkStore
import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.data.device.ThemeApplier
import dk.rohden.denz.data.user.LocalUserInitializer
import dk.rohden.denz.sync.data.FirstFrame
import dk.rohden.denz.testing.EMAIL
import dk.rohden.denz.testing.RecordedRequests
import dk.rohden.denz.testing.account
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import javax.inject.Inject

/** What `DenzApplication` starts, then Home: neither the sign-in component nor the API client is built. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class AppStartSignInTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val rule = createEmptyComposeRule()

    @Inject
    lateinit var devicePreferences: DataStore<Preferences>

    // The members DenzApplication injects, resolved only when the test starts the app.
    @Inject
    lateinit var startUp: dagger.Lazy<StartUp>

    private lateinit var requests: RecordedRequests

    @Before
    fun record() {
        requests = RecordedRequests()
        FakeAuthModule.authClients.set(0)
        FakeAuthModule.meApis.set(0)
        hiltRule.inject()
    }

    // The DataStore lives as long as the test process.
    @After
    fun clearStoredState() {
        runBlocking(Dispatchers.IO) { devicePreferences.edit { it.clear() } }
        requests.close()
    }

    @Test
    fun startingSignedOutBuildsNoSignInOrApiClientAndSendsNoRequest() =
        assertStartDoesNoSignInWork(AccountState.SignedOut)

    @Test
    fun startingSignedInBuildsNoSignInOrApiClientAndSendsNoRequest() {
        runBlocking(Dispatchers.IO) { AccountLinkStore(devicePreferences, Clock.systemUTC()).save(account()) }

        assertStartDoesNoSignInWork(AccountState.SignedIn(EMAIL))
    }

    @Test
    fun theActivityReportsItsFirstFrameSoThatSyncCanStart() {
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitForIdle()

            runBlocking { withTimeout(WAIT_MILLIS) { startUp.get().firstFrame.await() } }
        }
    }

    private fun assertStartDoesNoSignInWork(expected: AccountState) {
        val app = startUp.get()
        app.themeApplier.start()
        app.localUserInitializer.initialize()

        ActivityScenario.launch(MainActivity::class.java).use {
            rule.onNodeWithText("Placeholder: Home", substring = true).assertExists()
            runBlocking { withTimeout(WAIT_MILLIS) { app.accountRepository.state.first { it == expected } } }
            rule.waitForIdle()

            assertThat(FakeAuthModule.authClients.get()).isEqualTo(0)
            assertThat(FakeAuthModule.meApis.get()).isEqualTo(0)
            assertThat(requests.uris).isEmpty()
        }
    }

    class StartUp
        @Inject
        constructor(
            val localUserInitializer: LocalUserInitializer,
            val themeApplier: ThemeApplier,
            val accountRepository: AccountRepository,
            val firstFrame: FirstFrame,
        )

    private companion object {
        const val WAIT_MILLIS = 10_000L
    }
}
