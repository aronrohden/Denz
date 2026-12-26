package dk.rohden.denz.auth

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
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
import dk.rohden.denz.account.data.AccountDeletionApiFactory
import dk.rohden.denz.auth.data.AccountApiFactory
import dk.rohden.denz.auth.data.AccountLinkStore
import dk.rohden.denz.auth.data.AuthClient
import dk.rohden.denz.auth.ui.ACCOUNT_PROGRESS_TAG
import dk.rohden.denz.data.api.model.MeResponse
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.di.AuthModule
import dk.rohden.denz.sync.data.SyncApiFactory
import dk.rohden.denz.testing.ACCOUNT_ID
import dk.rohden.denz.testing.FakeAuthClient
import dk.rohden.denz.testing.FakeDeletionApi
import dk.rohden.denz.testing.FakeMeApi
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.OTHER_ACCOUNT_ID
import dk.rohden.denz.testing.account
import dk.rohden.denz.testing.meResponse
import dk.rohden.denz.testing.replacingTheFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.time.Clock
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

private annotation class Linked

/** Profile, the real repository and the real storage, with the sign-in service and the API replaced. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h891dp")
class SignInFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    // Before the activity is launched: the app reads the link when it is created, so a linked device needs it stored.
    @get:Rule(order = 1)
    val storedLink =
        object : TestWatcher() {
            override fun starting(description: Description) {
                hiltRule.inject()
                if (description.getAnnotation(Linked::class.java) != null) storeLink()
            }
        }

    @get:Rule(order = 2)
    val rule = createAndroidComposeRule<MainActivity>()

    @Inject
    lateinit var authClient: AuthClient

    @Inject
    lateinit var meApi: AccountApiFactory

    @Inject
    lateinit var localUser: LocalUserRepository

    @Inject
    lateinit var devicePreferences: DataStore<Preferences>

    @Inject
    lateinit var database: DenzDatabase

    @Inject
    lateinit var queue: LocalUserWriteQueue

    private val auth get() = authClient as FakeAuthClient
    private val me get() = meApi as FakeMeApi

    private val connectivity
        get() = ApplicationProvider.getApplicationContext<Context>().getSystemService(ConnectivityManager::class.java)

    @Before
    fun goOnline() {
        // Off the main thread, where StrictMode, which an earlier test may have installed, allows disk work.
        runBlocking(Dispatchers.IO) {
            WorkManagerTestInitHelper.initializeTestWorkManager(ApplicationProvider.getApplicationContext())
        }
        val capabilities = ShadowNetworkCapabilities.newInstance()
        shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(connectivity).setNetworkCapabilities(connectivity.activeNetwork, capabilities)
        runBlocking(Dispatchers.IO) { localUser.ensureLocalUser() }
    }

    private fun goOffline() {
        shadowOf(connectivity).setNetworkCapabilities(connectivity.activeNetwork, null)
    }

    // The DataStore lives as long as the test process.
    @After
    fun clearStoredState() {
        runBlocking(Dispatchers.IO) { replacingTheFile { devicePreferences.edit { it.clear() } } }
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
        rule.onNodeWithText("Exercises").assertExists()
        rule.onNodeWithText("Profile").performClick()

        answer.complete(meResponse(ACCOUNT_ID, hasCloudData = false))
        await("Signed in")
        rule.onNodeWithText("aron@example.com").assertExists()
        assertThat(auth.signIns.size).isEqualTo(1)
        assertThat(me.bearers).containsExactly("Bearer token-interactive")
    }

    @Test
    fun theConflictPromptSurvivesARecreationAndCloudDataReplacesTheName() {
        runBlocking(Dispatchers.IO) { localUser.setDisplayName("Aron") }
        me.answer = { meResponse(ACCOUNT_ID, hasCloudData = true) }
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

    @Test
    fun keepingTheDataOnSignOutShowsLocalOnlyWithTheNameUnchanged() {
        runBlocking(Dispatchers.IO) { localUser.setDisplayName("Aron") }
        openProfile()
        signIn()

        openSignOut()
        confirmSignOut()

        await("Local only")
        rule.onNodeWithText("Sign in").assertExists()
        rule.onNodeWithText("Aron").assertExists()
        rule.waitUntil(WAIT_MILLIS) { auth.signOuts.value == 1 }
    }

    @Test
    fun removingALotOfDataShowsProgressWhileTheAppStaysUsableAndThenAFreshUser() {
        runBlocking(Dispatchers.IO) {
            localUser.setDisplayName("Aron")
            val profile = checkNotNull(database.userProfileDao().findLive())
            database.withTransaction {
                repeat(MANY_ROWS) {
                    database.userProfileDao().insert(profile.copy(id = "row-$it", deletedAt = profile.createdAt))
                }
            }
        }
        openProfile()
        signIn()
        val release = CompletableDeferred<Unit>()
        // Holds the removal in the write order, so that the state during it can be looked at.
        queue.enqueue { release.await() }

        openSignOut()
        rule.onNodeWithText("Remove data from this device").performClick()
        confirmSignOut()

        await("Signing out…")
        rule.onNodeWithTag(ACCOUNT_PROGRESS_TAG).assertExists()
        rule.onNodeWithText("Home").performClick()
        rule.onNodeWithText("Placeholder: Home", substring = true).assertExists()
        rule.onNodeWithText("Profile").performClick()
        await("Signing out…")

        release.complete(Unit)

        await("Local only")
        await("Add your name")
        val rows =
            runBlocking(Dispatchers.IO) {
                database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM user_profile").use {
                    check(it.moveToFirst())
                    it.getInt(0)
                }
            }
        assertThat(rows).isEqualTo(1)
    }

    @Test
    @Linked
    fun anEndedSessionAsksToSignInAgainWhileTheRestWorksAndTheSameAccountReturns() {
        runBlocking(Dispatchers.IO) { localUser.setDisplayName("Aron") }

        openProfileWith("Sign in again")
        rule.onNodeWithText("Home").performClick()
        rule.onNodeWithText("Placeholder: Home", substring = true).assertExists()
        rule.onNodeWithText("Plan").performClick()
        rule.onNodeWithText("Exercises").assertExists()
        rule.onNodeWithText("Profile").performClick()
        rule.onNodeWithText("Aron").assertExists()

        rule.onNode(hasText("Sign in again") and hasClickAction()).performClick()

        await("Signed in")
        rule.onNode(isDialog()).assertDoesNotExist()
        assertThat(auth.loginHints).containsExactly("aron@example.com")
        assertThat(me.bearers).isEmpty()
    }

    @Test
    @Linked
    fun signingInAgainWithAnotherAccountSaysToSignOutFirst() {
        openProfileWith("Sign in again")
        auth.account = account(OTHER_ACCOUNT_ID, username = "other@example.com")

        rule.onNode(hasText("Sign in again") and hasClickAction()).performClick()

        await("Sign out first to use a different account")
        rule.onNode(hasText("Sign in again") and hasClickAction()).assertExists()
        rule.onNodeWithText("other@example.com").assertDoesNotExist()
    }

    @Test
    @Linked
    fun signingInAgainWhileOfflineSaysThatItNeedsAConnection() {
        openProfileWith("Sign in again")
        goOffline()

        rule.onNode(hasText("Sign in again") and hasClickAction()).performClick()

        await("Sign-in needs an internet connection")
        rule.onNode(hasText("Sign in again") and hasClickAction()).assertExists()
        assertThat(auth.signIns).isEmpty()
    }

    // A linked device whose sign-in component no longer has the account.
    private fun storeLink() {
        runBlocking(Dispatchers.IO) { AccountLinkStore(devicePreferences, Clock.systemUTC()).save(account()) }
    }

    private fun openProfile() = openProfileWith("Sign in")

    private fun openProfileWith(text: String) {
        rule.onNodeWithText("Profile").performClick()
        await(text)
    }

    private fun signIn() {
        rule.onNodeWithText("Sign in").performClick()
        await("Signed in")
    }

    private fun openSignOut() {
        rule.onNode(hasText("Sign out") and hasClickAction() and hasAnyAncestor(isDialog()).not()).performClick()
    }

    private fun confirmSignOut() {
        rule.onNode(hasText("Sign out") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
    }

    private fun await(text: String) {
        rule.waitUntil(WAIT_MILLIS) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private companion object {
        const val WAIT_MILLIS = 10_000L
        const val MANY_ROWS = 5_000
    }
}

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [AuthModule::class])
object FakeAuthModule {
    // How often the sign-in component and the API client were built.
    val authClients = AtomicInteger()
    val meApis = AtomicInteger()

    @Provides
    @Singleton
    fun provideAuthClient(): AuthClient = FakeAuthClient().also { authClients.incrementAndGet() }

    @Provides
    @Singleton
    fun provideMeApi(): AccountApiFactory = FakeMeApi().also { meApis.incrementAndGet() }

    @Provides
    @Singleton
    fun provideSyncApiFactory(): SyncApiFactory = SyncApiFactory { FakeSyncServer(MutableClock()).api(it) }

    @Provides
    @Singleton
    fun provideAccountDeletionApiFactory(): AccountDeletionApiFactory = FakeDeletionApi()
}
