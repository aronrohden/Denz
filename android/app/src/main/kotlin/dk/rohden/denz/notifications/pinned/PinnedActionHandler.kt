package dk.rohden.denz.notifications.pinned

import dk.rohden.denz.data.timer.RestTimerController
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.data.workout.HistoryReader
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.CurrentRules
import dk.rohden.denz.domain.workout.HistoryKey
import dk.rohden.denz.domain.workout.HistorySummary
import dk.rohden.denz.domain.workout.SkipSet
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.historyKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Does what a button of the pinned card asks for, also in a process that was just started for it. One that no longer
 * fits the workout, as from an earlier card, changes nothing.
 */
@Singleton
class PinnedActionHandler
    @Inject
    constructor(
        private val store: ActiveWorkoutStore,
        private val rest: RestTimerController,
        private val history: HistoryReader,
        private val writes: LocalUserWriteQueue,
        private val interactions: SessionInteractions,
        private val publisher: PinnedSessionPublisher,
    ) {
        /** Returns once what was changed is stored and the card shows it. */
        suspend fun handle(request: PinnedActionRequest) {
            store.ensureLoaded()
            rest.withoutScreen {
                val known = if (request.action == PinnedAction.SET_DONE) historyOfCurrent() else emptyMap()
                // Checked and changed in one turn of the main thread, so that nothing comes in between.
                val done =
                    withContext(Dispatchers.Main.immediate) {
                        val workout = store.workout.value?.takeIf { it.id == request.workoutId }
                        workout != null && perform(request, workout, known)
                    }
                if (done) {
                    interactions.signal()
                    // Returns after the writes that were made before it.
                    writes.submit {}
                }
            }
            publisher.refresh()
        }

        private suspend fun historyOfCurrent(): Map<HistoryKey, HistorySummary> {
            val workout = store.workout.value
            val entry = workout?.let(CurrentRules::currentExercise) ?: return emptyMap()
            return history.observe(setOf(entry.historyKey), workout.id).first()
        }

        private fun perform(
            request: PinnedActionRequest,
            workout: Workout,
            known: Map<HistoryKey, HistorySummary>,
        ): Boolean =
            when (request.action) {
                PinnedAction.SET_DONE -> setDone(request, workout, known)
                PinnedAction.SKIP_SET -> skipSet(request, workout)
                PinnedAction.SKIP_REST -> skipRest(request)
            }

        /** As SET DONE on the workout screen, with its Undo there. */
        private fun setDone(
            request: PinnedActionRequest,
            workout: Workout,
            known: Map<HistoryKey, HistorySummary>,
        ): Boolean {
            val setId = request.currentSetId(workout)
            val values = setId?.let { PinnedCardRules.setDoneValues(workout, known) }
            if (setId == null || values == null) return false
            val completed = CompleteSet(setId, values)
            val undo = completed.inverse(workout)
            store.apply(completed)
            interactions.offerUndo(workout.id, undo)
            return true
        }

        private fun skipSet(
            request: PinnedActionRequest,
            workout: Workout,
        ): Boolean {
            val setId = request.currentSetId(workout) ?: return false
            store.apply(SkipSet(setOf(setId)))
            return true
        }

        private fun skipRest(request: PinnedActionRequest): Boolean {
            val timerId = request.timerId?.takeIf { it == rest.state.value?.id } ?: return false
            rest.skipIfId(timerId)
            return true
        }

        private fun PinnedActionRequest.currentSetId(workout: Workout): String? =
            CurrentRules.currentSet(workout)?.id?.takeIf { it == setId }
    }
