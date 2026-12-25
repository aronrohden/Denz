package dk.rohden.denz.sync.data

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import dk.rohden.denz.auth.data.AccountRepository
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.auth.data.AuthException
import dk.rohden.denz.testing.ACCOUNT_ID
import dk.rohden.denz.testing.EMAIL
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.OTHER_ACCOUNT_ID
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.account
import dk.rohden.denz.testing.registryWithNotes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.time.Duration

private val REMOVAL_PENDING = booleanPreferencesKey("local_data_removal_pending")
private val LINKED_ACCOUNT = stringPreferencesKey("account_id")

/** When a run works, for whom, and when it stops. */
@RunWith(RobolectricTestRunner::class)
class SyncEngineTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = FakeSyncServer(MutableClock())
    private lateinit var device: SyncDevice

    @Before
    fun open() {
        device = SyncDevice(folder.root, server)
    }

    @After
    fun close() = device.close()

    private suspend fun state() =
        device.fixture.database
            .syncStateDao()
            .find()

    private suspend fun signInWithAName() {
        device.signIn()
        device.fixture.localUser.setDisplayName("Aron")
    }

    private fun isNameDirty() =
        device.store
            .findLive(
                device.registry.find("user_profile")!!,
            )!!
            .isDirty

    /** More rows than one request takes. */
    private suspend fun signInWithNotes(count: Int) {
        device.signIn()
        device.createNoteTable()
        device.registry = registryWithNotes
        repeat(count) { device.addNote(it + 1, "note $it") }
    }

    @Test
    fun aSignedOutDeviceSendsAndFetchesNothing() =
        runTest {
            device.fixture.localUser.setDisplayName("Aron")

            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertThat(server.requests).isEmpty()
            assertThat(state()).isNull()
        }

    @Test
    fun aPendingRemovalKeepsTheRunFromReadingOrSending() =
        runTest {
            signInWithAName()
            device.fixture.store { it[REMOVAL_PENDING] = true }

            assertThat(device.sync()).isEqualTo(SyncOutcome.RETRY)

            assertThat(server.requests).isEmpty()
            assertThat(state()).isNull()
            assertThat(device.fixture.auth.silentCalls.value).isEqualTo(0)
        }

    @Test
    fun aRemovalMarkedBetweenTwoBatchesStopsTheNextOne() =
        runTest {
            signInWithNotes(40)
            server.after = { device.fixture.store { it[REMOVAL_PENDING] = true } }

            assertThat(device.sync()).isEqualTo(SyncOutcome.RETRY)

            assertThat(server.pushes.map { it.size }).containsExactly(30)
            assertThat(server.requests.size).isEqualTo(1)
            // The answer was not stored either.
            assertThat(device.note(1)?.isDirty).isEqualTo(true)
            assertThat(state()?.lastSuccessAt).isNull()
        }

    @Test
    fun anotherAccountLinkedBetweenTwoBatchesStopsTheNextOne() =
        runTest {
            signInWithNotes(40)
            server.after = { device.fixture.store { it[LINKED_ACCOUNT] = OTHER_ACCOUNT_ID } }

            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertThat(server.requests.map { it.accountId }).containsExactly(ACCOUNT_ID)
            assertThat(device.note(1)?.isDirty).isEqualTo(true)
        }

    @Test
    fun dataWipedBetweenTwoBatchesStopsTheRunWithoutWritingItsState() =
        runTest {
            signInWithAName()
            server.after = { device.fixture.database.clearAllTables() }

            assertThat(device.sync()).isEqualTo(SyncOutcome.RETRY)

            assertThat(server.requests.size).isEqualTo(1)
            assertThat(state()).isNull()
        }

    @Test
    fun theTokenOfAnotherMsalAccountIsNeverUsed() =
        runTest {
            signInWithAName()
            device.fixture.auth.cached = account(OTHER_ACCOUNT_ID)
            val silentCalls = device.fixture.auth.silentCalls.value

            assertThat(device.sync()).isEqualTo(SyncOutcome.FAILURE)

            assertThat(server.requests).isEmpty()
            assertThat(device.fixture.auth.silentCalls.value).isEqualTo(silentCalls)
            assertThat(device.fixture.repository.state.value).isEqualTo(AccountState.SignInAgain(EMAIL))
            assertThat(state()?.lastError).isEqualTo("needs_sign_in")
        }

    @Test
    fun aChangedLinkGivesNoTokenAndLeavesTheSessionAlone() =
        runTest {
            signInWithAName()

            val token = device.fixture.repository.silentToken(OTHER_ACCOUNT_ID)

            assertThat(token).isEqualTo(AccountRepository.SilentToken.AccountChanged)
            assertThat(device.fixture.repository.state.value).isEqualTo(AccountState.SignedIn(EMAIL))
        }

    @Test
    fun aLinkThatChangedWhileWaitingForTheSignInComponentGetsNoToken() =
        runTest {
            signInWithAName()
            val fixture = device.fixture
            val release = CompletableDeferred<Unit>()
            fixture.auth.silentGate = release
            val silentCalls = fixture.auth.silentCalls.value
            // Holds the sign-in component until it is released.
            val first = async { fixture.repository.silentToken(ACCOUNT_ID) }
            fixture.auth.silentCalls.first { it > silentCalls }
            val reads = fixture.dataStore.reads.value
            val waiting = async { fixture.repository.silentToken(ACCOUNT_ID) }
            fixture.dataStore.reads.first { it > reads }

            fixture.store { it[LINKED_ACCOUNT] = OTHER_ACCOUNT_ID }
            release.complete(Unit)

            first.await()
            assertThat(waiting.await()).isEqualTo(AccountRepository.SilentToken.AccountChanged)
            assertThat(fixture.auth.silentCalls.value).isEqualTo(silentCalls + 1)
        }

    @Test
    fun anEndedSessionIsAnsweredAtOnce() =
        runTest {
            signInWithAName()
            device.fixture.auth.silentFailure = AuthException.UiRequired()
            assertThat(device.sync()).isEqualTo(SyncOutcome.FAILURE)
            device.fixture.repository.state
                .first { it == AccountState.SignInAgain(EMAIL) }
            val silentCalls = device.fixture.auth.silentCalls.value

            val token = device.fixture.repository.silentToken(ACCOUNT_ID)

            assertThat(token).isEqualTo(AccountRepository.SilentToken.NeedsSignIn)
            assertThat(device.fixture.auth.silentCalls.value).isEqualTo(silentCalls)
        }

    @Test
    fun aForcedRefreshIsAskedOfTheSignInComponent() =
        runTest {
            signInWithAName()

            val token = device.fixture.repository.silentToken(ACCOUNT_ID, forceRefresh = true)

            assertThat(token).isInstanceOf(AccountRepository.SilentToken.Granted::class)
            assertThat((token as AccountRepository.SilentToken.Granted).accessToken).isEqualTo("token-renewed")
            assertThat(device.fixture.auth.forcedRefreshes.value).isEqualTo(1)
        }

    @Test
    fun aTokenThatCannotBeFetchedOfflineIsTriedAgainLater() =
        runTest {
            signInWithAName()
            device.fixture.auth.silentFailure = AuthException.Network()

            assertThat(device.sync()).isEqualTo(SyncOutcome.RETRY)

            assertThat(server.requests).isEmpty()
            assertThat(state()?.consecutiveFailures).isEqualTo(1)
            assertThat(device.fixture.repository.state.value).isEqualTo(AccountState.SignedIn(EMAIL))
        }

    @Test
    fun aRefusedRenewedTokenEndsTheSession() =
        runTest {
            signInWithAName()
            server.before = { throw httpFailure(401) }

            assertThat(device.sync()).isEqualTo(SyncOutcome.FAILURE)

            assertThat(device.fixture.repository.state.value).isEqualTo(AccountState.SignInAgain(EMAIL))
            assertThat(state()?.lastError).isEqualTo("needs_sign_in")
            assertThat(isNameDirty()).isEqualTo(true)
        }

    @Test
    fun temporaryFailuresAreCountedAndKeepTheChanges() =
        runTest {
            signInWithAName()
            server.before = { throw httpFailure(503) }
            assertThat(device.sync()).isEqualTo(SyncOutcome.RETRY)
            server.before = { throw IOException("offline") }
            assertThat(device.sync()).isEqualTo(SyncOutcome.RETRY)

            assertThat(state()?.consecutiveFailures).isEqualTo(2)
            assertThat(state()?.lastError).isEqualTo("network")
            assertThat(state()?.lastSuccessAt).isNull()
            assertThat(isNameDirty()).isEqualTo(true)

            server.before = {}
            device.clock.advance(Duration.ofMinutes(1))
            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertThat(state()?.consecutiveFailures).isEqualTo(0)
            assertThat(state()?.lastError).isNull()
            assertThat(state()?.lastSuccessAt).isEqualTo(device.clock.millis())
            assertThat(isNameDirty()).isEqualTo(false)
        }

    @Test
    fun rowsAreSentThirtyAtATime() =
        runTest {
            signInWithNotes(70)

            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertThat(server.pushes.map { it.size }).containsExactly(30, 30, 10)
            assertThat(server.rows().size).isEqualTo(70)
            assertThat((1..70).filter { device.note(it)!!.isDirty }).isEmpty()
        }

    @Test
    fun aRunStopsStartingRequestsAfterEightMinutes() =
        runTest {
            signInWithNotes(70)
            server.after = { device.clock.advance(Duration.ofMinutes(5)) }

            assertThat(device.sync()).isEqualTo(SyncOutcome.CONTINUE)

            assertThat(server.pushes.map { it.size }).containsExactly(30, 30)
            assertThat((1..70).count { device.note(it)!!.isDirty }).isEqualTo(10)
        }

    @Test
    fun aChangeMadeDuringTheRunIsSentBeforeItEnds() =
        runTest {
            signInWithAName()
            server.after = {
                if (it.pushed == null) {
                    server.after = {}
                    device.fixture.localUser.setDisplayName("Aron R")
                }
            }

            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertThat(
                server
                    .row("user_profile")
                    ?.fields
                    ?.get("display_name")
                    ?.v,
            ).isEqualTo("Aron R")
            assertThat(isNameDirty()).isEqualTo(false)
        }

    @Test
    fun aRefusedRowIsRecordedAndNotSentAgainWhileItIsUnchanged() =
        runTest {
            signInWithAName()
            server.reject = { "invalid_value" }

            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)
            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)

            // The second run sends no row; it only asks whether the server has changed.
            assertThat(server.pushes.map { it.size }).containsExactly(1, 0)
            val rejections =
                device.fixture.database
                    .syncStateDao()
                    .rejections()
            assertThat(rejections.map { it.type to it.code }).containsExactly("user_profile" to "invalid_value")
            assertThat(isNameDirty()).isEqualTo(true)

            server.reject = { null }
            device.fixture.localUser.setDisplayName("Aron R")
            assertThat(device.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertThat(
                device.fixture.database
                    .syncStateDao()
                    .rejections(),
            ).isEmpty()
            assertThat(isNameDirty()).isEqualTo(false)
        }

    private fun httpFailure(code: Int) = HttpException(Response.error<Any>(code, "".toResponseBody()))
}
