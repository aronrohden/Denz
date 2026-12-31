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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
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
        private val clock: Clock,
        @ProcessLifecycle private val lifecycle: Lifecycle,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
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
                    .map { workout -> workout?.let { it.id to it.startedAt } }
                    .distinctUntilChanged()
                    .flatMapLatest { running ->
                        if (running == null) {
                            flowOf(null)
                        } else {
                            val (id, startedAt) = running
                            database
                                .abandonedWorkoutDao()
                                .observeFirstStartAfter(id, startedAt.toEpochMilli())
                                .map { id to it?.let(Instant::ofEpochMilli) }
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

        private suspend fun finishWhenDue(check: Check) {
            while (true) {
                val due = check.due(check.workout) ?: return
                val wait = Duration.between(clock.instant(), due.at)
                if (wait <= Duration.ZERO) break
                delay(wait.toMillis())
            }
            withContext(Dispatchers.Main.immediate) {
                // An action made meanwhile counts, and a write that failed is not retried until its message was shown.
                val current = store.workout.value?.takeIf { it.id == check.workout.id } ?: return@withContext
                val due = check.due(current)?.takeIf { it.at <= clock.instant() }
                if (due != null && !store.writeFailed.value) store.apply(AutoFinish(due.at, due.reason))
            }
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
