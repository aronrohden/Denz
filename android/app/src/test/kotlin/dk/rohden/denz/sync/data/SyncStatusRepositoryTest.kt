package dk.rohden.denz.sync.data

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.ACCOUNT_ID
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SyncDevice
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.time.Duration

/** The status and the dot as derived from the real account, storage and engine. */
@RunWith(RobolectricTestRunner::class)
class SyncStatusRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = FakeSyncServer(MutableClock())
    private lateinit var device: SyncDevice
    private lateinit var statuses: SyncStatusRepository

    @Before
    fun open() {
        device = SyncDevice(folder.root, server)
        statuses = device.statuses()
    }

    @After
    fun close() = device.close()

    @Test
    fun signedOutThereIsNoStatusAndNoDot() =
        runTest {
            device.fixture.storeUserData()

            statuses.status.test {
                assertThat(awaitItem()).isEqualTo(SyncStatus.Hidden)
                expectNoEvents()
            }
            statuses.attention.test { assertThat(awaitItem()).isFalse() }
        }

    @Test
    fun theStatusFollowsASuccessfulRunAndTheTimeSinceIt() =
        runTest {
            device.signIn()

            statuses.status.test {
                await(SyncStatus.NotSyncedYet)
                device.sync()
                await(SyncStatus.Synced(Duration.ZERO))
                device.clock.advance(Duration.ofMinutes(5))
                await(SyncStatus.Synced(Duration.ofMinutes(5)))
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun aChangeMadeOfflineWaitsAndIsSyncedOnceTheNetworkReturns() =
        runTest {
            device.signIn()
            device.sync()

            statuses.status.test {
                await(SyncStatus.Synced(Duration.ZERO))
                device.fixture.online = false
                await(SyncStatus.Offline(0, Duration.ZERO))
                device.fixture.preferences.setWeightUnit(WeightUnit.LB)
                await(SyncStatus.Offline(1, Duration.ZERO))
                device.fixture.online = true
                device.sync()
                await(SyncStatus.Synced(Duration.ZERO))
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun refusedChangesAreCountedAndTryAgainForgetsThem() =
        runTest {
            device.signIn()
            device.sync()
            device.fixture.storeUserData()
            server.reject = { "invalid_value" }
            device.sync()

            statuses.status.test {
                await(SyncStatus.Error(SyncError.Refused(2)))
                statuses.tryAgain()
                await(SyncStatus.Synced(Duration.ZERO))
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun aSingleTemporaryFailureShowsNoErrorAndTheThirdInARowDoes() =
        runTest {
            device.signIn()
            device.sync()
            server.before = { throw IOException("timeout") }
            device.sync()

            statuses.attention.test {
                assertThat(awaitItem()).isFalse()
                statuses.status.test {
                    await(SyncStatus.Synced(Duration.ZERO))
                    device.sync()
                    device.sync()
                    await(SyncStatus.Error(SyncError.RepeatedFailures))
                    cancelAndIgnoreRemainingEvents()
                }
                assertThat(awaitItem()).isEqualTo(true)
            }
        }

    @Test
    fun anEndedSessionIsAnErrorWithTheDot() =
        runTest {
            device.signIn()
            device.sync()

            statuses.attention.test {
                assertThat(awaitItem()).isFalse()
                device.fixture.repository.sessionRefused(ACCOUNT_ID)
                assertThat(awaitItem()).isEqualTo(true)
            }
            statuses.status.test { await(SyncStatus.Error(SyncError.SessionEnded)) }
        }

    @Test
    fun theDotAppearsWhenTheLastSuccessGetsOlderThanADayWithoutAnythingBeingStored() =
        runTest {
            device.signIn()
            device.sync()

            statuses.attention.test {
                assertThat(awaitItem()).isFalse()
                device.clock.advance(Duration.ofHours(25))
                assertThat(awaitItem()).isEqualTo(true)
            }
        }

    @Test
    fun whatWasSyncedWithAnotherAccountIsNotShown() =
        runTest {
            device.signIn()
            device.sync()
            device.signOutKeepingData()
            device.signIn("another-account")

            statuses.status.test {
                await(SyncStatus.NotSyncedYet)
                expectNoEvents()
            }
        }

    private suspend fun ReceiveTurbine<SyncStatus>.await(expected: SyncStatus) {
        while (true) {
            if (awaitItem() == expected) return
        }
    }
}
