package dk.rohden.denz.data.workout

import androidx.lifecycle.Lifecycle
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.ProcessLifecycle
import dk.rohden.denz.domain.workout.AutoFinish
import dk.rohden.denz.domain.workout.AutoFinishDue
import dk.rohden.denz.domain.workout.AutoFinishRules
import dk.rohden.denz.domain.workout.AutoFinishSettings
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.sync.data.FirstFrame
import dk.rohden.denz.sync.data.PullBeforeAutoFinish
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Finishes the active workout of this install once an enabled rule applies, at the instant it applied. Nothing runs in
 * the background: a workout that became due while the app was not running is finished the next time it is.
 */
@Singleton
class AutoFinishSupervisor
    @Inject
    constructor(
        private val firstFrame: FirstFrame,
        private val database: DenzDatabase,
        private val store: ActiveWorkoutStore,
        private val preferences: UserPreferencesRepository,
        private val pull: PullBeforeAutoFinish,
        private val clock: Clock,
        @ProcessLifecycle private val lifecycle: Lifecycle,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        // The sync asked for before finishing one workout at one instant, so that each is only asked for once.
        private var sync: Pair<Pair<String, Instant>, Deferred<Unit>>? = null

        fun start() {
            scope.launch {
                firstFrame.await()
                supervise()
            }
        }

        @OptIn(ExperimentalCoroutinesApi::class)
        private suspend fun supervise() {
            store.ensureLoaded()
            val laterStart =
                store.workout
                    .map { workout -> workout?.let { it.id to it.countFrom } }
                    .distinctUntilChanged()
                    .flatMapLatest { running ->
                        if (running == null) {
                            flowOf(null)
                        } else {
                            val (id, countFrom) = running
                            firstStartAfter(id, countFrom).map { id to it }
                        }
                    }
            val settings = preferences.observe().map { it?.autoFinish ?: AutoFinishSettings() }.distinctUntilChanged()
            // A delay does not run while the device sleeps, so coming to the front checks again.
            val inFront =
                lifecycle.currentStateFlow
                    .map { it.isAtLeast(Lifecycle.State.STARTED) }
                    .distinctUntilChanged()
            combine(store.workout, laterStart, settings, inFront) { workout, later, chosen, _ ->
                workout?.takeIf { it.id == later?.first }?.let { Check(it, chosen, listOfNotNull(later?.second)) }
            }.collectLatest { check -> check?.let { finishWhenDue(it) } }
        }

        private fun firstStartAfter(
            id: String,
            countFrom: Instant,
        ): Flow<Instant?> =
            database
                .abandonedWorkoutDao()
                .observeFirstStartAfter(id, countFrom.toEpochMilli())
                .map { it?.let(Instant::ofEpochMilli) }

        private suspend fun finishWhenDue(check: Check) {
            var due: AutoFinishDue
            while (true) {
                due = check.due(check.workout) ?: return
                val wait = Duration.between(clock.instant(), due.at)
                if (wait <= Duration.ZERO) break
                delay(wait.toMillis())
            }
            awaitSync(check.workout.id, due.at)
            // What the sync stored may not have reached the store or the later starts yet.
            store.reload()
            val later = firstStartAfter(check.workout.id, check.workout.countFrom).first()
            val checked = check.copy(laterStarts = listOfNotNull(later))
            withContext(Dispatchers.Main.immediate) {
                // An action made meanwhile counts, and a write that failed is not retried until its message was shown.
                val current = store.workout.value?.takeIf { it.id == check.workout.id } ?: return@withContext
                val dueNow = checked.due(current)?.takeIf { it.at <= clock.instant() }
                if (dueNow != null && !store.writeFailed.value) store.apply(AutoFinish(dueNow.at, dueNow.reason))
            }
        }

        // Not cancelled with the check: rows that arrive restart the check, which then continues the same wait.
        private suspend fun awaitSync(
            workoutId: String,
            dueAt: Instant,
        ) {
            val key = workoutId to dueAt
            val wait =
                sync?.takeIf { it.first == key }?.second
                    ?: scope.async { pull.await() }.also { sync = key to it }
            wait.await()
        }

        private data class Check(
            val workout: Workout,
            val settings: AutoFinishSettings,
            val laterStarts: List<Instant>,
        ) {
            fun due(current: Workout): AutoFinishDue? =
                AutoFinishRules.due(current, settings, laterStarts, zoneOf(current.zoneId))
        }
    }

/** A synced zone that this device does not know counts as UTC. */
internal fun zoneOf(id: String): ZoneId =
    try {
        ZoneId.of(id)
    } catch (_: DateTimeException) {
        ZoneOffset.UTC
    }
