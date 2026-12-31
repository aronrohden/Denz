package dk.rohden.denz.data.workout

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.data.user.AutoFinishChoice
import dk.rohden.denz.domain.workout.AutoFinishReason
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.UndoComplete
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.sync.data.FirstFrame
import dk.rohden.denz.sync.data.PullBeforeAutoFinish
import dk.rohden.denz.sync.data.SyncStateEntity
import dk.rohden.denz.testing.FakeNetworkMonitor
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.TestProcess
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.concurrent.atomic.AtomicInteger

/** The supervisor over real storage, with a clock and a lifecycle the test moves. Workouts start at [NOW]. */
@RunWith(RobolectricTestRunner::class)
class AutoFinishSupervisorTest {
    private val clock = MutableClock(NOW)
    private val data = MasterDataFixture(clock = clock)
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness, zone = ZoneOffset.UTC)
    private val firstFrame = FirstFrame()
    private val process = TestProcess()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val account = MutableStateFlow<AccountState>(AccountState.SignedOut)
    private val network = FakeNetworkMonitor()
    private val syncs = AtomicInteger()

    /** What the sync asked for before a finish does. Nothing: it does not answer. */
    private var onSync: suspend () -> Unit = {}

    @After
    fun close() {
        scope.cancel()
        harness.awaitTrue { scope.coroutineContext.job.isCompleted }
        harness.close()
        data.close()
    }

    private fun supervisor(): AutoFinishSupervisor {
        val requestSync: suspend () -> Unit = {
            syncs.incrementAndGet()
            onSync()
        }
        return AutoFinishSupervisor(
            firstFrame,
            data.database,
            workouts.store,
            data.preferences,
            PullBeforeAutoFinish(account, network, requestSync, data.database, clock),
            clock,
            process.lifecycle,
            scope,
        )
    }

    private fun supervise() {
        supervisor().start()
        firstFrame.report()
        harness.runCurrent()
    }

    private fun startPush(): String {
        val occurrence = workouts.startStrength()
        val id = checkNotNull(workouts.await { workouts.starter.startPlanned(occurrence) })
        harness.awaitTrue { workouts.stored(id) != null }
        return id
    }

    private fun stored(id: String): Workout = checkNotNull(workouts.stored(id)).toWorkout()

    private fun setDone() {
        val set =
            checkNotNull(workouts.store.workout.value)
                .exercises
                .flatMap { it.sets }
                .first { it.status == SetStatus.Known.PENDING }
        workouts.store.apply(CompleteSet(set.id, SetValues(reps = 8, weightKg = 60.0)))
        data.awaitWrites()
    }

    /** Lets everything that is due happen, then tells whether [id] is still active. */
    private fun staysActive(id: String): Boolean {
        repeat(20) {
            Thread.sleep(5)
            harness.runCurrent()
        }
        data.awaitWrites()
        return stored(id).state == WorkoutState.Known.ACTIVE
    }

    private fun awaitFinished(id: String): Workout {
        harness.awaitTrue { stored(id).state == WorkoutState.Known.AUTO_FINISHED }
        return stored(id)
    }

    private fun passed(duration: Duration) {
        clock.advance(duration)
        process.leaveFront()
        harness.runCurrent()
        process.comeToFront()
        harness.runCurrent()
    }

    private fun insertOtherWorkout(startedAt: Instant) {
        val other = stored(startedId).copy(id = "other", startedAt = startedAt, ownerInstallId = "tablet")
        runBlocking { data.database.workoutDao().insert(other.toLogEntity(clock.instant())) }
    }

    private lateinit var startedId: String

    @Test
    fun anAbandonedWorkoutIsFinishedAtTheDueInstantWithItsPendingSetsSkipped() {
        val id = startPush()
        clock.advance(Duration.ofMinutes(10))
        setDone()
        clock.advance(Duration.ofHours(4))

        supervise()

        val finished = awaitFinished(id)
        assertThat(finished.finishedAt).isEqualTo(NOW.plus(Duration.ofMinutes(190)))
        assertThat(finished.autoFinishReason).isEqualTo(AutoFinishReason.Known.INACTIVITY)
        assertThat(finished.exercises.flatMap { it.sets }.map { it.status })
            .containsExactly(SetStatus.Known.COMPLETED, SetStatus.Known.SKIPPED, SetStatus.Known.SKIPPED)
        assertThat(finished.reviewCount).isEqualTo(2)
        assertThat(finished.reviewPending).isEqualTo(true)
        assertThat(workouts.store.workout.value).isNull()
    }

    @Test
    fun midnightFinishesItAtTheStartOfTheNextDay() {
        // Started at 23:00 in the start zone, with the last action at 23:40.
        workouts.zone = ZoneOffset.ofHours(15)
        val id = startPush()
        data.awaitWrites()
        workouts.await { data.preferences.setAutoFinish(AutoFinishChoice.AfterInactivity(false)) }
        clock.advance(Duration.ofMinutes(40))
        setDone()
        clock.advance(Duration.ofMinutes(50))

        supervise()

        val finished = awaitFinished(id)
        assertThat(finished.finishedAt).isEqualTo(NOW.plus(Duration.ofHours(1)))
        assertThat(finished.autoFinishReason).isEqualTo(AutoFinishReason.Known.MIDNIGHT)
    }

    @Test
    fun aWorkoutThatStartsElsewhereFinishesItAtThatStartWhenItArrives() {
        startedId = startPush()
        supervise()

        clock.advance(Duration.ofMinutes(30))
        insertOtherWorkout(NOW.plus(Duration.ofMinutes(20)))

        val finished = awaitFinished(startedId)
        assertThat(finished.finishedAt).isEqualTo(NOW.plus(Duration.ofMinutes(20)))
        assertThat(finished.autoFinishReason).isEqualTo(AutoFinishReason.Known.NEW_START)
    }

    @Test
    fun loggingEveryTenMinutesKeepsItOpenForHours() {
        val occurrence = workouts.startStrength()
        workouts.await { data.preferences.setAutoFinish(AutoFinishChoice.AtMidnight(false)) }
        val id = checkNotNull(workouts.await { workouts.starter.startPlanned(occurrence) })
        harness.awaitTrue { workouts.stored(id) != null }
        supervise()
        val first =
            checkNotNull(workouts.store.workout.value)
                .exercises
                .first()
                .sets
                .first()

        repeat(24) {
            passed(Duration.ofMinutes(10))
            workouts.store.apply(CompleteSet(first.id, SetValues(reps = 8, weightKg = 60.0)))
            workouts.store.apply(UndoComplete(first.id))
        }

        assertThat(staysActive(id)).isEqualTo(true)
    }

    @Test
    fun withEveryRuleOffItStaysActive() {
        val id = startPush()
        workouts.await {
            data.preferences.setAutoFinish(AutoFinishChoice.AfterInactivity(false))
            data.preferences.setAutoFinish(AutoFinishChoice.AtMidnight(false))
            data.preferences.setAutoFinish(AutoFinishChoice.OnNewStart(false))
        }
        supervise()

        passed(Duration.ofDays(2))

        assertThat(staysActive(id)).isEqualTo(true)
    }

    @Test
    fun aWorkoutOfAnotherInstallIsLeftAlone() {
        startedId = startPush()
        insertOtherWorkout(NOW.minus(Duration.ofDays(1)))
        clock.advance(Duration.ofMinutes(1))
        supervise()

        passed(Duration.ofHours(4))

        awaitFinished(startedId)
        assertThat(staysActive("other")).isEqualTo(true)
    }

    @Test
    fun itWaitsForTheDueInstantWhileTheAppRuns() {
        val id = startPush()
        supervise()
        assertThat(staysActive(id)).isEqualTo(true)

        clock.advance(Duration.ofHours(3))
        harness.advanceBy(Duration.ofHours(3).toMillis())

        assertThat(awaitFinished(id).finishedAt).isEqualTo(NOW.plus(Duration.ofHours(3)))
    }

    @Test
    fun comingToTheFrontChecksAgainAfterTheDeviceSlept() {
        val id = startPush()
        supervise()

        // Once everything stored has arrived, only the delay or coming to the front looks at the clock again.
        assertThat(staysActive(id)).isEqualTo(true)
        clock.advance(Duration.ofHours(5))
        assertThat(staysActive(id)).isEqualTo(true)
        process.leaveFront()
        harness.runCurrent()
        process.comeToFront()

        assertThat(awaitFinished(id).finishedAt).isEqualTo(NOW.plus(Duration.ofHours(3)))
    }

    @Test
    fun nothingHappensBeforeTheFirstFrame() {
        val id = startPush()
        clock.advance(Duration.ofHours(5))
        supervisor().start()

        assertThat(staysActive(id)).isEqualTo(true)

        firstFrame.report()
        awaitFinished(id)
    }

    @Test
    fun aShorterTimeoutAppliesToTheRunningWorkout() {
        val id = startPush()
        supervise()
        clock.advance(Duration.ofMinutes(100))
        assertThat(staysActive(id)).isEqualTo(true)

        workouts.await { data.preferences.setAutoFinish(AutoFinishChoice.Timeout(Duration.ofMinutes(90))) }

        assertThat(awaitFinished(id).finishedAt).isEqualTo(NOW.plus(Duration.ofMinutes(90)))
    }

    @Test
    fun afterARestartTheWorkoutIsBackWithEveryLoggedSetUnlessARuleApplied() {
        val id = startPush()
        setDone()
        workouts.endProcess()
        clock.advance(Duration.ofHours(1))
        supervise()

        workouts.await { workouts.store.ensureLoaded() }
        assertThat(workouts.store.workout.value).isNotNull()
        assertThat(
            workouts.store.workout.value
                ?.exercises
                ?.flatMap { it.sets }
                ?.first()
                ?.status,
        ).isEqualTo(SetStatus.Known.COMPLETED)

        passed(Duration.ofHours(3))

        awaitFinished(id)
    }

    /** A workout that became due an hour ago, on a signed-in device that has asked for its sync. */
    private fun dueAndWaiting(): String {
        val id = startPush()
        setDone()
        clock.advance(Duration.ofHours(4))
        account.value = AccountState.SignedIn(null)
        supervise()
        harness.awaitTrue { syncs.get() == 1 }
        return id
    }

    private fun syncState(
        succeeded: Instant? = null,
        attempted: Instant = clock.instant(),
        failures: Int = 0,
    ) = runBlocking {
        data.database.syncStateDao().save(
            SyncStateEntity(
                accountId = "account",
                boundAt = 0,
                cursor = "",
                registryHash = "",
                lastSuccessAt = succeeded?.toEpochMilli(),
                lastAttemptAt = attempted.toEpochMilli(),
                consecutiveFailures = failures,
            ),
        )
    }

    /** As a pull would, past the queue. */
    private fun pulled(
        id: String,
        change: (WorkoutLogEntity) -> WorkoutLogEntity,
    ) = runBlocking { data.database.workoutDao().update(change(checkNotNull(workouts.stored(id)).log)) }

    @Test
    fun aSignedInDeviceFinishesOnlyOnceItsSyncSucceeded() {
        val id = dueAndWaiting()
        assertThat(staysActive(id)).isEqualTo(true)

        syncState(succeeded = clock.instant())

        assertThat(awaitFinished(id).finishedAt).isEqualTo(NOW.plus(Duration.ofHours(3)))
        assertThat(syncs.get()).isEqualTo(1)
    }

    @Test
    fun aWorkoutThatTheSyncShowsContinuedElsewhereIsNotFinished() {
        onSync = {
            pulled(startedId) { it.copy(ownerInstallId = "phone") }
            syncState(succeeded = clock.instant())
        }
        startedId = startPush()
        clock.advance(Duration.ofHours(4))
        account.value = AccountState.SignedIn(null)

        supervise()

        harness.awaitTrue { syncs.get() == 1 && workouts.store.workout.value == null }
        assertThat(staysActive(startedId)).isEqualTo(true)
    }

    @Test
    fun aWorkoutThatTheSyncShowsStillInUseIsNotFinished() {
        onSync = {
            pulled(startedId) { it.copy(lastActivityAt = clock.instant()) }
            syncState(succeeded = clock.instant())
        }
        startedId = startPush()
        clock.advance(Duration.ofHours(4))
        account.value = AccountState.SignedIn(null)

        supervise()

        harness.awaitTrue { syncs.get() == 1 }
        assertThat(staysActive(startedId)).isEqualTo(true)
    }

    @Test
    fun onlyAFailureOfARunStartedAfterTheWaitEndsIt() {
        syncState(attempted = clock.instant(), failures = 2)
        val id = dueAndWaiting()
        val before = clock.instant().minusMillis(1)

        // The run that was under way fails, then the one asked for starts.
        syncState(attempted = before, failures = 3)
        assertThat(staysActive(id)).isEqualTo(true)
        syncState(failures = 3)
        assertThat(staysActive(id)).isEqualTo(true)

        syncState(failures = 4)

        awaitFinished(id)
    }

    @Test
    fun aSyncThatDoesNotAnswerIsGivenUpAfterFifteenSeconds() {
        val id = dueAndWaiting()

        harness.advanceBy(14_999)
        assertThat(staysActive(id)).isEqualTo(true)
        harness.advanceBy(1)

        assertThat(awaitFinished(id).finishedAt).isEqualTo(NOW.plus(Duration.ofHours(3)))
    }

    @Test
    fun checkingAgainDuringTheWaitAsksForNoSecondSyncAndKeepsItsLimit() {
        val id = dueAndWaiting()

        harness.advanceBy(10_000)
        passed(Duration.ofSeconds(10))
        assertThat(staysActive(id)).isEqualTo(true)
        harness.advanceBy(5_000)

        awaitFinished(id)
        assertThat(syncs.get()).isEqualTo(1)
    }

    @Test
    fun anActionDuringTheWaitKeepsTheWorkoutActive() {
        val id = dueAndWaiting()

        setDone()
        syncState(succeeded = clock.instant())

        assertThat(staysActive(id)).isEqualTo(true)
    }

    @Test
    fun anOfflineDeviceFinishesWithoutWaiting() {
        network.online = false
        account.value = AccountState.SignedIn(null)
        val id = startPush()
        clock.advance(Duration.ofHours(4))

        supervise()

        awaitFinished(id)
        assertThat(syncs.get()).isEqualTo(0)
    }

    @Test
    fun aDeviceWaitingForANewSignInFinishesWithoutWaiting() {
        account.value = AccountState.SignInAgain(null)
        val id = startPush()
        clock.advance(Duration.ofHours(4))

        supervise()

        awaitFinished(id)
        assertThat(syncs.get()).isEqualTo(0)
    }

    /** A workout of another install, started at [NOW], beside one that started the next morning, continued here. */
    private fun continuedTheNextDay(): String {
        val id = startPush()
        data.awaitWrites()
        pulled(id) { it.copy(ownerInstallId = "tablet") }
        startedId = id
        clock.advance(Duration.ofHours(21))
        insertOtherWorkout(clock.instant())
        clock.advance(Duration.ofHours(1))
        workouts.endProcess()
        assertThat(workouts.await { workouts.starter.continueHere(id) }).isEqualTo(true)
        data.awaitWrites()
        return id
    }

    @Test
    fun aWorkoutContinuedTheNextDayStaysActive() {
        val id = continuedTheNextDay()
        supervise()
        setDone()

        assertThat(staysActive(id)).isEqualTo(true)
    }

    @Test
    fun midnightAfterContinuingIsTheNextOne() {
        workouts.await { data.preferences.setAutoFinish(AutoFinishChoice.AfterInactivity(false)) }
        val id = continuedTheNextDay()
        val midnight =
            clock
                .instant()
                .truncatedTo(ChronoUnit.DAYS)
                .plus(Duration.ofDays(1))
        supervise()
        assertThat(staysActive(id)).isEqualTo(true)

        passed(Duration.ofDays(1))

        val finished = awaitFinished(id)
        assertThat(finished.finishedAt).isEqualTo(midnight)
        assertThat(finished.autoFinishReason).isEqualTo(AutoFinishReason.Known.MIDNIGHT)
    }

    @Test
    fun aWorkoutStartedAfterContinuingFinishesItAtThatStart() {
        val id = continuedTheNextDay()
        supervise()
        val started = clock.instant().plus(Duration.ofHours(1))
        clock.advance(Duration.ofMinutes(90))

        val other = stored(id).copy(id = "later", startedAt = started, ownerInstallId = "tablet")
        runBlocking { data.database.workoutDao().insert(other.toLogEntity(clock.instant())) }

        val finished = awaitFinished(id)
        assertThat(finished.finishedAt).isEqualTo(started)
        assertThat(finished.autoFinishReason).isEqualTo(AutoFinishReason.Known.NEW_START)
    }
}
