package dk.rohden.denz.notifications.pinned

import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.timer.RestTimerController
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.data.workout.HistoryReader
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.timer.RestClock
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.historyKey
import dk.rohden.denz.notifications.NotificationCategory
import dk.rohden.denz.notifications.NotificationGate
import dk.rohden.denz.notifications.entryName
import dk.rohden.denz.sync.data.FirstFrame
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

private const val MIN_UPDATE_MILLIS = 1_000L
private const val SETTLE_MILLIS = 50L

/**
 * Keeps the pinned session card as the active workout is: the first change shows at once, later ones at most once a
 * second with the latest state. The chronometer counts on its own.
 */
@Singleton
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class PinnedSessionPublisher
    @Inject
    constructor(
        private val store: ActiveWorkoutStore,
        private val rest: RestTimerController,
        private val gate: NotificationGate,
        private val dismissal: PinnedDismissal,
        private val exercises: ExerciseRepository,
        private val history: HistoryReader,
        private val renderer: PinnedCardRenderer,
        private val firstFrame: FirstFrame,
        private val clock: Clock,
        @ApplicationScope private val scope: CoroutineScope,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) {
        private val posting = Mutex()

        // What the card last showed, guarded by [posting].
        private var posted: PinnedCardModel? = null

        // The last settled model the publisher has seen.
        @Volatile
        private var latest: PinnedCardModel? = null

        // Runs for a second after each post, during which the card is not updated on its own.
        @Volatile
        private var cooling: Job? = null

        /** Call once. */
        fun start() {
            scope.launch(dispatcher) {
                // A shown card is kept right also in a process that never draws, as one that only syncs.
                if (!renderer.isShown()) firstFrame.await()
                // Before that, no workout would read as none.
                store.ensureLoaded()
                // One action changes the log and then the rest, which are shown as one change.
                models()
                    .debounce(SETTLE_MILLIS)
                    .onEach { latest = it }
                    .conflate()
                    .collect {
                        awaitCooled()
                        show { latest }
                    }
            }
        }

        /** Brings the card up to date now, for a broadcast whose process may end right after it. */
        suspend fun refresh() {
            store.ensureLoaded()
            show { models().first() }
        }

        // Also waits for the second after a post that [refresh] made meanwhile.
        private suspend fun awaitCooled() {
            do {
                val waited = cooling
                waited?.join()
            } while (waited !== cooling)
        }

        /** [current] is read inside the lock, so that a slow caller cannot put an older card over a newer one. */
        private suspend fun show(current: suspend () -> PinnedCardModel?) =
            posting.withLock {
                val model = current()
                // One that was swiped or removed meanwhile is posted again.
                if (model == null || model != posted || !renderer.isShown()) {
                    posted = null
                    if (renderer.render(model)) {
                        posted = model
                        cooling = scope.launch(dispatcher) { delay(MIN_UPDATE_MILLIS) }
                    }
                }
            }

        private fun models(): Flow<PinnedCardModel?> {
            val known =
                store.workout
                    .map { workout -> workout?.exercises.orEmpty().mapTo(mutableSetOf()) { it.exerciseId } }
                    .distinctUntilChanged()
                    .flatMapLatest { exercises.observeByIds(it) }
            val performed =
                store.workout
                    .map { workout ->
                        workout?.let { it.id to it.exercises.mapTo(mutableSetOf()) { e -> e.historyKey } }
                    }.distinctUntilChanged()
                    .flatMapLatest { asked ->
                        if (asked == null) flowOf(emptyMap()) else history.observe(asked.second, asked.first)
                    }
            val card =
                combine(gate.observeEnabled(NotificationCategory.PINNED_SESSION), dismissal.workoutId, ::Pair)
            return combine(store.workout, known, performed, running(), card) {
                workout,
                exercises,
                history,
                timer,
                (enabled, dismissed),
                ->
                val inputs = PinnedCardInputs(workout, timer, history, enabled, dismissed, clock.instant())
                PinnedCardRules.model(inputs) { entryName(it, exercises) }
            }.distinctUntilChanged()
        }

        /** The rest timer, and null once it is over: a finished one can stay while Denz is not on screen. */
        private fun running(): Flow<RestTimer?> =
            rest.stateOnceRestored.transformLatest { timer ->
                emit(timer)
                if (timer != null) {
                    delay(RestClock.remaining(timer, clock.instant()).toMillis())
                    emit(null)
                }
            }
    }
