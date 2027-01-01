package dk.rohden.denz.data.timer

import androidx.lifecycle.Lifecycle
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.ProcessLifecycle
import dk.rohden.denz.domain.timer.RestClock
import dk.rohden.denz.domain.timer.RestDecision
import dk.rohden.denz.domain.timer.RestRules
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.WorkoutEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The rest timer of the active workout of this install, the one every surface shows. It follows the logging in the
 * same turn of the main thread as the edit.
 */
@Singleton
class RestTimerController
    @Inject
    constructor(
        private val store: ActiveWorkoutStore,
        private val rest: RestInfoSource,
        private val timers: RestTimerStore,
        private val alerter: RestAlerter,
        private val alarm: RestEndAlarm,
        private val clock: Clock,
        @ProcessLifecycle private val lifecycle: Lifecycle,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        private val timer = MutableStateFlow<RestTimer?>(null)
        private var started = false
        private val restored = CompletableDeferred<Unit>()

        /** Null while nobody rests. */
        val state: StateFlow<RestTimer?> = timer.asStateFlow()

        /**
         * [state] from when the stored rest has been read, for a screen that must not take a rest that is not read yet
         * for none.
         */
        val stateOnceRestored: Flow<RestTimer?> =
            flow {
                restored.await()
                emitAll(timer)
            }

        /** Call on the main thread. Later calls do nothing. */
        fun start() {
            if (started) return
            started = true
            val restoring = scope.launch { restore() }
            restoring.invokeOnCompletion { restored.complete(Unit) }
            scope.launch(Dispatchers.Main.immediate) {
                store.events.collect {
                    // What was just logged is newer than what was stored.
                    restoring.cancel()
                    follow(it)
                }
            }
            scope.launch(Dispatchers.Main.immediate) {
                store.active.collect { active ->
                    timer.update { it?.takeIf { rest -> rest.workoutId == active?.workoutId } }
                }
            }
            scope.launch(Dispatchers.Main.immediate) {
                val inFront =
                    lifecycle.currentStateFlow
                        .map { it.isAtLeast(Lifecycle.State.STARTED) }
                        .distinctUntilChanged()
                combine(timer, inFront) { running, front -> running.takeIf { front } }
                    .collectLatest { it?.let { running -> endWhenOver(running) } }
            }
            scope.launch {
                // Not before, or the stored rest would be removed unread.
                restoring.join()
                timer.collect {
                    timers.save(it)
                    // Saved first, so that the alarm finds what it was set for.
                    alarm.follow(it)
                }
            }
        }

        /**
         * For a [change] made without a screen. It sees the stored rest, a set it logs gets the rest it calls for, and
         * what it leaves is stored before this returns, as the process may end then.
         */
        suspend fun <T> withoutScreen(change: suspend () -> T): T {
            restored.await()
            rest.awaitLoaded(
                store.active.value
                    ?.exercises
                    .orEmpty()
                    .mapTo(mutableSetOf()) { it.exerciseId },
            )
            val result = change()
            val running = timer.value
            timers.save(running)
            alarm.follow(running)
            return result
        }

        /** Ends the rest without an alert. */
        fun skip() {
            timer.value = null
        }

        /** As [skip], but only while the rest is still the one [timerId] names. */
        fun skipIfId(timerId: String) {
            timer.update { it?.takeUnless { running -> running.id == timerId } }
        }

        fun extendBy30() {
            timer.update { it?.let { running -> RestClock.extend(running, clock.instant()) } }
        }

        fun millisLeft(timer: RestTimer): Long = RestClock.remaining(timer, clock.instant()).toMillis()

        /**
         * Removes and returns the rest [timerId] names if it is over while Denz is not on screen, for the caller to
         * tell about. Otherwise null: the end is then signalled on screen, or there is nothing to tell.
         */
        suspend fun takeEndedAway(timerId: String): RestTimer? {
            restored.await()
            return withContext(Dispatchers.Main.immediate) {
                timer.value?.takeIf {
                    it.id == timerId &&
                        !onScreen &&
                        RestClock.isOver(it, clock.instant()) &&
                        timer.compareAndSet(it, null)
                }
            }
        }

        private val onScreen get() = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

        private suspend fun restore() {
            val saved = timers.load(clock.instant()) ?: return
            store.ensureLoaded()
            withContext(Dispatchers.Main.immediate) {
                // One that ended while Denz was gone is not shown on screen.
                val shown = !(onScreen && RestClock.isOver(saved, clock.instant()))
                if (shown && store.active.value?.workoutId == saved.workoutId) timer.value = saved
            }
        }

        private fun follow(event: WorkoutEvent) {
            when (event) {
                is WorkoutEvent.SetCompleted -> timer.value = restAfter(event)
                is WorkoutEvent.SetUndone -> timer.update { it?.takeUnless { rest -> rest.setId == event.setId } }
                is WorkoutEvent.Finished -> timer.value = null
            }
        }

        private fun restAfter(completed: WorkoutEvent.SetCompleted): RestTimer? {
            val active = store.active.value ?: return null
            val decision = RestRules.decide(completed, active, rest.info.value) as? RestDecision.Start
            return decision?.let {
                RestTimer(
                    id = "${completed.setId}:${completed.at.toEpochMilli()}",
                    workoutId = active.workoutId,
                    setId = completed.setId,
                    startedAt = completed.at,
                    endsAt = completed.at.plusSeconds(it.seconds.toLong()),
                    lengthSeconds = it.seconds,
                )
            }
        }

        /** Runs only while Denz is on screen. A delay stops while the device sleeps, so each return checks again. */
        private suspend fun endWhenOver(running: RestTimer) {
            var left = RestClock.remaining(running, clock.instant())
            // A rest that ended while Denz was away is not signalled on the way back.
            val endedAway = left <= Duration.ZERO
            while (left > Duration.ZERO) {
                delay(left.toMillis())
                left = RestClock.remaining(running, clock.instant())
            }
            // Whoever clears it signals it, so each rest is signalled once.
            if (timer.compareAndSet(running, null) && !endedAway) scope.launch { alerter.alert() }
        }
    }
