package dk.rohden.denz.sync.data

import android.annotation.SuppressLint
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.await
import androidx.work.impl.WorkManagerImpl
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.registryWithNotes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.junit.Test
import java.io.IOException
import java.time.Duration
import kotlin.time.Duration.Companion.seconds

/** How a new request meets the work that is already queued, running or waiting. */
class SyncQueueingTest : SyncSchedulingHarness() {
    @Test
    fun theDelayedRunIsDueWhenTheEarliestHoldEndsAlsoAfterTheClockWasCorrected() =
        test {
            phone.registry = registryWithNotes
            phone.createNoteTable()
            signedInAndSynced()
            phone.addNote(1, "Squat")
            phone.addNote(2, "Bench")
            assertThat(phone.sync()).isEqualTo(SyncOutcome.SUCCESS)
            later()
            phone.deleteNote(1)
            phone.clock.advance(Duration.ofSeconds(4))
            phone.deleteNote(2)

            assertThat(phone.sync()).isEqualTo(SyncOutcome.SUCCESS)

            // The first deletion was made 4 seconds ago.
            assertThat(queued(HELD_SYNC_WORK).initialDelayMillis).isEqualTo(7_000L)

            // Both are now stamped far ahead of the clock.
            phone.clock.advance(Duration.ofDays(-1))
            assertThat(phone.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertThat(queued(HELD_SYNC_WORK).initialDelayMillis).isEqualTo(11_000L)
        }

    @Test
    fun requestsDuringARunQueueOneRunBehindIt() =
        test {
            signedInAndSynced()
            val arrived = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            server.before = {
                arrived.complete(Unit)
                release.await()
            }
            scheduler.syncNow()
            val running = queued().id
            driver.setAllConstraintsMet(running)
            arrived.await()

            scheduler.syncNow()
            scheduler.syncNow()

            assertThat(works().filterNot { it.state.isFinished }.map { it.state }.sorted())
                .containsExactly(WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED)
            release.complete(Unit)
            awaitWork(running) { it.state.isFinished }
            assertThat(runQueuedSync().state).isEqualTo(WorkInfo.State.SUCCEEDED)
        }

    @Test
    fun anEditWhileARunWaitsOutItsBackoffIsSyncedWithinTheDebounce() =
        test {
            signedInAndSynced()
            triggers().start()
            phone.fixture.drain()
            delay(SHORT_DEBOUNCE)
            server.before = { throw IOException("down") }
            val failed = queued().id
            driver.setAllConstraintsMet(failed)
            awaitWork(failed) { it.state == WorkInfo.State.ENQUEUED && it.runAttemptCount == 1 }
            server.before = {}
            later()

            phone.fixture.localUser.setDisplayName("Aron")

            workManager.getWorkInfosForUniqueWorkFlow(SYNC_WORK).first { infos ->
                infos.any { !it.state.isFinished && it.id != failed }
            }
            // Not behind the waiting run: its own delay does not apply, only the network does.
            assertThat(queued().runAttemptCount).isEqualTo(0)
            assertThat(runQueuedSync().state).isEqualTo(WorkInfo.State.SUCCEEDED)
            assertThat(
                server
                    .row("user_profile")
                    ?.fields
                    ?.get("display_name")
                    ?.v,
            ).isEqualTo("Aron")
        }

    @Test
    fun severalBurstsOfEditsWhileOfflineStackNoRuns() =
        test {
            signedInAndSynced()
            triggers().start()
            phone.fixture.drain()
            delay(SHORT_DEBOUNCE)

            repeat(3) { burst ->
                val before = queued().id
                later()
                phone.fixture.localUser.setDisplayName("Burst $burst")
                workManager.getWorkInfosForUniqueWorkFlow(SYNC_WORK).first { infos ->
                    infos.any { !it.state.isFinished && it.id != before }
                }
            }

            assertThat(works().filterNot { it.state.isFinished }.map { it.state })
                .containsExactly(WorkInfo.State.ENQUEUED)
        }

    @Test
    fun rowsAlreadyWaitingOrRefusedAtAppStartStartNoSecondSync() =
        test {
            signedInAndSynced()
            later()
            server.reject = { "invalid_value" }
            phone.fixture.localUser.setDisplayName("Refused")
            assertThat(phone.sync()).isEqualTo(SyncOutcome.SUCCESS)
            phone.fixture.preferences.setWeightUnit(WeightUnit.LB)
            assertThat(dirtyRows()).hasSize(2)

            triggers().start()
            phone.fixture.drain()
            val atStart = queued().id
            delay(SHORT_DEBOUNCE * 3)

            // A second request would have replaced the queued run.
            assertThat(queued().id).isEqualTo(atStart)

            later()
            phone.fixture.preferences.setDistanceUnit(DistanceUnit.MI)

            workManager.getWorkInfosForUniqueWorkFlow(SYNC_WORK).first { infos ->
                infos.any { !it.state.isFinished && it.id != atStart }
            }
        }

    @Test
    fun aSignOutThatFailsWhileNothingCanBeQueuedLeavesTheUserSignedIn() =
        test {
            phone.signIn()
            scheduler.onSignedIn()
            phone.fixture.dataStore.failWrites = true
            refuseNewWork()

            phone.fixture.repository.signOut(removeData = false)

            assertThat(phone.fixture.awaitMessage()).isEqualTo(AccountState.MessageKind.SignOutFailed)
            assertThat(phone.fixture.repository.state.value).isInstanceOf<AccountState.SignedIn>()
            // Nothing was queued again, so the writes were refused.
            assertThat(allSyncWork().filterNot { it.state.isFinished }).isEmpty()
        }

    @Test
    fun aSignInWhileNothingCanBeQueuedIsStillASignIn() =
        test {
            refuseNewWork()

            phone.signIn()

            assertThat(phone.fixture.repository.state.value).isInstanceOf<AccountState.SignedIn>()
            assertThat(phone.fixture.repository.message.value).isNull()
            assertThat(allSyncWork()).isEmpty()
        }

    // As with full storage: WorkManager cannot store a new request.
    @SuppressLint("RestrictedApi")
    private fun refuseNewWork() {
        WorkManagerImpl
            .getInstance(ApplicationProvider.getApplicationContext())
            .workDatabase.openHelper.writableDatabase
            .execSQL("CREATE TRIGGER refuse BEFORE INSERT ON WorkSpec BEGIN SELECT RAISE(ABORT, 'full'); END")
    }
}
