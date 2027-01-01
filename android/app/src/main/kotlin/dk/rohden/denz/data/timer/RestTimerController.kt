package dk.rohden.denz.data.timer

import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.domain.timer.RestClock
import dk.rohden.denz.domain.timer.RestDecision
import dk.rohden.denz.domain.timer.RestRules
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.WorkoutEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
        private val clock: Clock,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        private val timer = MutableStateFlow<RestTimer?>(null)
        private var started = false

        /** Null while nobody rests. */
        val state: StateFlow<RestTimer?> = timer.asStateFlow()

        /** Call on the main thread. Later calls do nothing. */
        fun start() {
            if (started) return
            started = true
            scope.launch(Dispatchers.Main.immediate) { store.events.collect(::follow) }
            scope.launch(Dispatchers.Main.immediate) {
                store.active.collect { active ->
                    timer.update { it?.takeIf { rest -> rest.workoutId == active?.workoutId } }
                }
            }
            scope.launch(Dispatchers.Main.immediate) {
                timer.collectLatest {
                    it?.let { running ->
                        endWhenOver(running)
                    }
                }
            }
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
            return decision?.let { timerOf(completed, active.workoutId, it.seconds) }
        }

        private fun timerOf(
            completed: WorkoutEvent.SetCompleted,
            workoutId: String,
            seconds: Int,
        ) = RestTimer(
            id = "${completed.setId}:${completed.at.toEpochMilli()}",
            workoutId = workoutId,
            setId = completed.setId,
            startedAt = completed.at,
            endsAt = completed.at.plusSeconds(seconds.toLong()),
            lengthSeconds = seconds,
        )

        private suspend fun endWhenOver(running: RestTimer) {
            while (true) {
                val left = RestClock.remaining(running, clock.instant())
                if (left <= Duration.ZERO) break
                delay(left.toMillis())
            }
            timer.compareAndSet(running, null)
        }
    }
