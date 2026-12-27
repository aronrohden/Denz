package dk.rohden.denz.sync.data

import android.app.Activity
import android.os.Looper
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.await
import androidx.work.testing.TestListenableWorkerBuilder
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNotIn
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.DenzApplication
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.data.sync.DirtyRow
import dk.rohden.denz.data.user.LocalDataWiper
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.ACCOUNT_ID
import dk.rohden.denz.testing.DEFAULT_COUNTS
import dk.rohden.denz.testing.meResponse
import dk.rohden.denz.testing.noteId
import dk.rohden.denz.testing.noteType
import dk.rohden.denz.testing.registryWithNotes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.io.IOException
import java.time.Duration

/** When sync is scheduled, run and cancelled. */
class SyncSchedulingTest : SyncSchedulingHarness() {
    @Test
    fun nothingOfSyncStartsBeforeTheFirstFrame() =
        test {
            phone.signIn()
            phone.fixture.localUser.setDisplayName("Aron")
            // Cancels the work of the sign-in, as a new process has none queued by itself.
            scheduler.cancelAll()
            workManager.pruneWork().await()
            // An error, so that both the status and the dot have something to show.
            phone.fixture.repository.sessionRefused(ACCOUNT_ID)
            val frame = FirstFrame()
            val statuses = phone.statuses(firstFrame = frame)
            val watching =
                listOf(
                    phone.fixture.scope.launch { statuses.status.collect {} },
                    phone.fixture.scope.launch { statuses.attention.collect {} },
                )
            val window = Robolectric.buildActivity(Activity::class.java).create()
            frame.reportAfterFirstDrawOf(window.get().window.decorView)

            triggers(firstFrame = frame).start()
            phone.fixture.drain()
            delay(SHORT_DEBOUNCE * 2)

            assertThat(allSyncWork()).isEmpty()
            assertThat(statuses.status.value).isEqualTo(SyncStatus.Hidden)
            assertThat(statuses.attention.value).isFalse()

            window.start().resume().visible()
            shadowOf(Looper.getMainLooper()).idle()

            workManager.getWorkInfosForUniqueWorkFlow(SYNC_WORK).first { it.isNotEmpty() }
            assertThat(works(PERIODIC_SYNC_WORK)).hasSize(1)
            statuses.status.first { it == SyncStatus.Error(SyncError.SessionEnded) }
            statuses.attention.first { it }
            watching.forEach { it.cancel() }
        }

    @Test
    fun aBurstOfEditsRunsOneSyncAfterTheLastChange() =
        test {
            signedInAndSynced()
            triggers().start()
            phone.fixture.drain()
            runQueuedSync()
            delay(SHORT_DEBOUNCE)
            val before = workIds()
            server.requests.clear()

            later()
            phone.fixture.localUser.setDisplayName("Aron")
            phone.fixture.preferences.setWeightUnit(WeightUnit.LB)
            phone.fixture.preferences.setDistanceUnit(DistanceUnit.MI)

            workManager.getWorkInfosForUniqueWorkFlow(SYNC_WORK).first { infos ->
                infos.any { !it.state.isFinished }
            }
            val request = queued().id
            delay(SHORT_DEBOUNCE * 2)
            // One run: a second request would have replaced it.
            assertThat(queued().id).isEqualTo(request)
            assertThat(request).isNotIn(*before.toTypedArray())
            runQueuedSync()
            assertThat(server.pushes.single().map { it.type }).containsExactly("user_profile", "user_preferences")
            assertThat(
                server
                    .row("user_profile")
                    ?.fields
                    ?.get("display_name")
                    ?.v,
            ).isEqualTo("Aron")
            assertThat(
                server
                    .row("user_preferences")
                    ?.fields
                    ?.get("distance_unit")
                    ?.v,
            ).isEqualTo("mi")
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aSyncIsDueFiveSecondsAfterTheLastChangeOfABurst() =
        runTest {
            val rows = MutableSharedFlow<Set<DirtyRow>>()
            val due = mutableListOf<Long>()
            backgroundScope.launch { rows.afterBurstsOfChanges().collect { due += testScheduler.currentTime } }
            runCurrent()
            // What is dirty when the watching starts is no change.
            rows.emit(emptySet())
            val name = DirtyRow("user_profile", "a", 2)

            rows.emit(setOf(name))
            advanceTimeBy(4_000)
            rows.emit(setOf(name.copy(revision = 3)))
            advanceTimeBy(4_000)
            rows.emit(setOf(name.copy(revision = 3), DirtyRow("user_preferences", "b", 2)))
            advanceTimeBy(4_999)
            assertThat(due).isEmpty()
            advanceTimeBy(2)

            assertThat(due).containsExactly(13_000L)

            // Rows that got synced are not a change.
            rows.emit(setOf(name.copy(revision = 3)))
            rows.emit(emptySet())
            advanceTimeBy(10_000)
            assertThat(due).containsExactly(13_000L)
        }

    @Test
    fun signedOutUseSchedulesAndSendsNothing() =
        test {
            triggers().start()
            phone.fixture.drain()

            phone.fixture.localUser.setDisplayName("Aron")
            phone.fixture.preferences.setWeightUnit(WeightUnit.LB)
            delay(SHORT_DEBOUNCE * 2)

            assertThat(allSyncWork()).isEmpty()
            assertThat(server.requests).isEmpty()
            assertThat(phone.name()).isEqualTo("Aron")
        }

    @Test
    fun aSignedInAppStartSyncsAtOnceAndSchedulesTheBackgroundSync() =
        test {
            signedInAndSynced()

            triggers().start()
            phone.fixture.drain()

            val periodic = queued(PERIODIC_SYNC_WORK)
            assertThat(periodic.periodicityInfo?.repeatIntervalMillis).isEqualTo(Duration.ofHours(6).toMillis())
            assertThat(periodic.periodicityInfo?.flexIntervalMillis).isEqualTo(Duration.ofHours(1).toMillis())
            assertThat(periodic.constraints.requiredNetworkType).isEqualTo(NetworkType.CONNECTED)
            assertThat(periodic.constraints.requiresBatteryNotLow()).isEqualTo(true)
            assertThat(queued().constraints.requiredNetworkType).isEqualTo(NetworkType.CONNECTED)
            assertThat(runQueuedSync().state).isEqualTo(WorkInfo.State.SUCCEEDED)
            assertThat(server.requests).hasSize(1)
        }

    @Test
    fun tryAgainRunsAtOnceInsteadOfWaitingOutTheBackoffAndTheStatusBecomesSyncedJustNow() =
        test {
            signedInAndSynced()
            val statuses = phone.statuses()
            server.before = { throw IOException("down") }
            phone.sync()
            phone.sync()
            scheduler.syncNow()
            val failed = queued().id
            driver.setAllConstraintsMet(failed)
            awaitWork(failed) { it.state == WorkInfo.State.ENQUEUED && it.runAttemptCount == 1 }
            statuses.status.first { it == SyncStatus.Error(SyncError.RepeatedFailures) }
            server.before = {}
            later()

            statuses.tryAgain()

            assertThat(queued().id).isNotEqualTo(failed)
            assertThat(runQueuedSync().state).isEqualTo(WorkInfo.State.SUCCEEDED)
            statuses.status.first { it == SyncStatus.Synced(Duration.ZERO) }
        }

    @Test
    fun aRunWithChangesToSendShowsHowManyAreLeft() =
        test {
            signedInAndSynced()
            val statuses = phone.statuses()
            phone.fixture.storeUserData()
            val answer = CompletableDeferred<Unit>()
            server.before = { answer.await() }
            scheduler.syncNow()
            val id = queued().id
            driver.setAllConstraintsMet(id)

            statuses.status.first { it == SyncStatus.Syncing(2) }
            answer.complete(Unit)

            awaitWork(id) { it.state.isFinished }
            statuses.status.first { it is SyncStatus.Synced }
        }

    @Test
    fun theBackgroundSyncBringsAnotherDevicesChangesWithoutTheAppBeingOpened() =
        test {
            signedInAndSynced()
            tablet.signIn()
            scheduler.onSignedIn()
            runQueuedSync()
            later()
            tablet.fixture.localUser.setDisplayName("From the tablet")
            tablet.sync()

            val periodic = queued(PERIODIC_SYNC_WORK).id
            driver.setPeriodDelayMet(periodic)
            driver.setAllConstraintsMet(periodic)

            phone.fixture.localUser
                .observe()
                .first { it?.displayName == "From the tablet" }
        }

    @Test
    fun aChangeMadeInAirplaneModeWaitsAndSyncsWhenTheNetworkReturns() =
        test {
            signedInAndSynced()
            later()

            phone.fixture.preferences.setDistanceUnit(DistanceUnit.MI)
            scheduler.syncNow()

            assertThat(
                phone.fixture.preferences
                    .observe()
                    .first()
                    ?.distanceUnit,
            ).isEqualTo(DistanceUnit.MI)
            assertThat(dirtyRows()).hasSize(1)
            assertThat(queued().runAttemptCount).isEqualTo(0)
            assertThat(server.requests).isEmpty()

            runQueuedSync()

            assertThat(
                server
                    .row("user_preferences")
                    ?.fields
                    ?.get("distance_unit")
                    ?.v,
            ).isEqualTo("mi")
            assertThat(dirtyRows()).isEmpty()
        }

    @Test
    fun itemsCreatedEditedAndDeletedOfflineReachTheOtherDeviceInTheirFinalState() =
        test {
            for (device in listOf(phone, tablet)) {
                device.registry = registryWithNotes
                device.createNoteTable()
                device.signIn()
                device.sync()
            }
            later()
            phone.addNote(1, "first")
            phone.addNote(2, "gone")
            later()
            val kept = checkNotNull(phone.note(1))
            phone.store.update(
                noteType,
                kept.copy(
                    localRevision = 2,
                    fields =
                        kept.fields + ("title" to kept.fields.getValue("title").copy("edited", phone.clock.millis())),
                ),
            )
            phone.deleteNote(2)
            // Past the undo window.
            later()
            scheduler.syncNow()

            runQueuedSync()
            tablet.sync()

            assertThat(
                tablet
                    .note(1)
                    ?.fields
                    ?.get("title")
                    ?.v,
            ).isEqualTo("edited")
            assertThat(tablet.note(1)?.deletedAt).isNull()
            assertThat(tablet.note(2)?.deletedAt).isNotNull()
            assertThat(
                server
                    .row("test_note", noteId(2))
                    ?.fields
                    .orEmpty()
                    .keys,
            ).isEmpty()
        }

    @Test
    fun aTemporaryFailureIsRetriedWithGrowingDelaysAndTheChangeStays() =
        test {
            signedInAndSynced()
            later()
            phone.fixture.localUser.setDisplayName("Aron")
            server.before = { throw IOException("unavailable") }
            scheduler.syncNow()
            val id = queued().id

            driver.setAllConstraintsMet(id)
            val first = awaitWork(id) { it.state == WorkInfo.State.ENQUEUED && it.runAttemptCount == 1 }
            driver.setInitialDelayMet(id)
            driver.setAllConstraintsMet(id)
            val second = awaitWork(id) { it.state == WorkInfo.State.ENQUEUED && it.runAttemptCount == 2 }

            assertThat(first.nextScheduleTimeMillis - WORK_CLOCK).isEqualTo(30_000L)
            assertThat(second.nextScheduleTimeMillis - WORK_CLOCK).isEqualTo(60_000L)
            assertThat(dirtyRows()).hasSize(1)
        }

    @Test
    fun whileARemovalIsPendingTheWorkIsRetriedAndSendsNothing() =
        test {
            phone.fixture.refuseRemoval()
            phone.fixture.me.answer = { meResponse(hasCloudData = true) }
            phone.fixture.localUser.setDisplayName("Aron")
            phone.fixture.repository.signIn(Activity())
            phone.fixture.repository.state
                .first { it is AccountState.Deciding }
            phone.fixture.repository.useCloudData()
            phone.fixture.repository.state
                .first { it is AccountState.SignedIn }
            scheduler.syncNow()
            val id = queued().id

            driver.setAllConstraintsMet(id)
            awaitWork(id) { it.state == WorkInfo.State.ENQUEUED && it.runAttemptCount == 1 }
            assertThat(server.requests).isEmpty()

            phone.fixture.allowRemoval()
            phone.fixture.awaitStored { it[LocalDataWiper.REMOVAL_PENDING_KEY] != true }
            driver.setInitialDelayMet(id)
            driver.setAllConstraintsMet(id)

            assertThat(awaitWork(id) { it.state.isFinished }.state).isEqualTo(WorkInfo.State.SUCCEEDED)
            assertThat(server.pushes).isEmpty()
            assertThat(server.requests).hasSize(1)
        }

    @Test
    fun aDeletionHeldBackForItsUndoIsSentByADelayedRun() =
        test {
            phone.registry = registryWithNotes
            phone.createNoteTable()
            signedInAndSynced()
            phone.addNote(1, "Squat")
            assertThat(phone.sync()).isEqualTo(SyncOutcome.SUCCESS)
            later()
            phone.deleteNote(1)
            scheduler.syncNow()

            runQueuedSync()

            assertThat(server.row("test_note", noteId(1))?.deletedAt).isNull()
            val held = queued(HELD_SYNC_WORK)
            // The undo snackbar and the moment it takes to appear.
            assertThat(held.initialDelayMillis).isEqualTo(11_000L)
            assertThat(held.constraints.requiredNetworkType).isEqualTo(NetworkType.CONNECTED)

            later()
            driver.setInitialDelayMet(held.id)
            driver.setAllConstraintsMet(held.id)
            assertThat(awaitWork(held.id) { it.state.isFinished }.state).isEqualTo(WorkInfo.State.SUCCEEDED)

            assertThat(server.row("test_note", noteId(1))?.deletedAt).isNotNull()
        }

    @Test
    fun aRunThatUsedItsTimeQueuesAContinuation() =
        test {
            phone.registry = registryWithNotes
            phone.createNoteTable()
            signedInAndSynced()
            repeat(31) { phone.addNote(it, "note $it") }
            server.after = { if (it.pushed != null) phone.clock.advance(Duration.ofMinutes(9)) }
            scheduler.syncNow()
            val id = queued().id

            driver.setAllConstraintsMet(id)
            assertThat(awaitWork(id) { it.state.isFinished }.state).isEqualTo(WorkInfo.State.SUCCEEDED)

            server.after = {}
            assertThat(runQueuedSync().state).isEqualTo(WorkInfo.State.SUCCEEDED)
            assertThat(server.rows()).hasSize(31)
        }

    @Test
    fun aRunStartedWhileAnotherRunsWaitsForIt() =
        test {
            phone.signIn()
            val arrived = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            server.before = {
                arrived.complete(Unit)
                release.await()
            }
            val engine = phone.engine()
            val oneTime = async { engine.run() }
            arrived.await()

            val periodic = async { engine.run() }
            delay(SHORT_DEBOUNCE)
            assertThat(server.requests).hasSize(1)
            release.complete(Unit)

            assertThat(oneTime.await()).isEqualTo(SyncOutcome.SUCCESS)
            assertThat(periodic.await()).isEqualTo(SyncOutcome.SUCCESS)
        }

    @Test
    fun signOutCancelsScheduledSyncsForKeepingAndForRemovingTheData() =
        test {
            for (removeData in listOf(false, true)) {
                phone.signIn()
                scheduler.onSignedIn()
                scheduler.syncAfter(Duration.ofSeconds(11))
                server.requests.clear()

                phone.fixture.repository.signOut(removeData)
                phone.fixture.awaitState(AccountState.SignedOut)

                assertThat(allSyncWork().filterNot { it.state.isFinished }, name = "removeData=$removeData").isEmpty()
                assertThat(server.requests).isEmpty()
            }
        }

    @Test
    fun signOutStopsARunningSync() =
        test {
            phone.signIn()
            phone.fixture.localUser.setDisplayName("Aron")
            val arrived = CompletableDeferred<Unit>()
            server.before = {
                arrived.complete(Unit)
                CompletableDeferred<Unit>().await()
            }
            scheduler.onSignedIn()
            val id = queued().id
            driver.setAllConstraintsMet(id)
            arrived.await()

            phone.fixture.repository.signOut(removeData = false)
            phone.fixture.awaitState(AccountState.SignedOut)

            awaitWork(id) { it.state == WorkInfo.State.CANCELLED }
            // The engine holds its lock until the cancelled run has ended.
            assertThat(phone.sync()).isEqualTo(SyncOutcome.SUCCESS)
            assertThat(server.requests).hasSize(1)
            // The name was not acknowledged; the untouched preferences are never sent.
            assertThat(dirtyRows().map { it.type }).containsExactly("user_profile")
        }

    @Test
    fun removingTheDataWhileABatchIsInFlightStoresNothingOfTheAnswer() =
        test {
            phone.signIn()
            phone.fixture.localUser.setDisplayName("Aron")
            server.after = {
                phone.fixture.repository.signOut(removeData = true)
                phone.fixture.awaitState(AccountState.SignedOut)
            }

            assertThat(phone.sync()).isEqualTo(SyncOutcome.SUCCESS)

            assertThat(server.requests).hasSize(1)
            assertThat(
                phone.fixture.database
                    .syncStateDao()
                    .find(),
            ).isNull()
            assertThat(phone.name()).isNull()
            // Only new rows: the new local user's two and the default content, none written since.
            val dirty = dirtyRows()
            assertThat(dirty.map { it.revision }.distinct()).containsExactly(1L)
            assertThat(dirty.groupingBy { it.type }.eachCount())
                .isEqualTo(DEFAULT_COUNTS + mapOf("user_profile" to 1, "user_preferences" to 1))
        }

    @Test
    fun aSignOutThatCannotBeStoredKeepsTheUserSignedInWithSyncScheduled() =
        test {
            phone.signIn()
            scheduler.onSignedIn()
            phone.fixture.dataStore.failWrites = true

            phone.fixture.repository.signOut(removeData = false)
            assertThat(phone.fixture.awaitMessage()).isEqualTo(AccountState.MessageKind.SignOutFailed)

            workManager.getWorkInfosForUniqueWorkFlow(PERIODIC_SYNC_WORK).first { infos ->
                infos.any { it.state == WorkInfo.State.ENQUEUED }
            }
            assertThat(queued().state).isEqualTo(WorkInfo.State.ENQUEUED)
            assertThat(phone.fixture.repository.state.value).isInstanceOf<AccountState.SignedIn>()
        }

    @Test
    fun theApplicationsWorkerFactoryBuildsTheSyncWorker() {
        val application = context as DenzApplication

        val worker =
            TestListenableWorkerBuilder<SyncWorker>(context)
                .setWorkerFactory(application.workManagerConfiguration.workerFactory)
                .build()

        assertThat(worker).isInstanceOf<SyncWorker>()
    }
}
