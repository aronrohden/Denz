package dk.rohden.denz.data.workout

import dk.rohden.denz.domain.workout.Discard
import dk.rohden.denz.domain.workout.Finish
import dk.rohden.denz.domain.workout.WorkoutEdit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** A finish or discard that can still be taken back. */
data class ClosedWorkout(
    val id: Long,
    val name: String,
    val discarded: Boolean,
)

/**
 * Finishing and discarding a workout. Both leave its screen, so the offer to undo them is held here for the whole app.
 * Call on the main thread.
 */
@Singleton
class ClosedWorkouts
    @Inject
    constructor(
        private val store: ActiveWorkoutStore,
    ) {
        private val offered = MutableStateFlow<ClosedWorkout?>(null)
        private var takeBack: (() -> Unit)? = null
        private var lastId = 0L

        val undoable: StateFlow<ClosedWorkout?> = offered.asStateFlow()

        fun finish() = close(Finish(), discarded = false)

        fun discard() = close(Discard(), discarded = true)

        /** A logged workout discarded from the log, which [restore] brings back. */
        fun discarded(
            name: String,
            restore: () -> Unit,
        ) = offer(name, discarded = true, restore)

        fun undo(id: Long) {
            val undone = takeBack?.takeIf { offered.value?.id == id } ?: return
            dismiss(id)
            undone()
        }

        fun dismiss(id: Long) {
            if (offered.value?.id != id) return
            offered.value = null
            takeBack = null
        }

        private fun close(
            edit: WorkoutEdit,
            discarded: Boolean,
        ) {
            val before = store.workout.value ?: return
            val inverse = edit.inverse(before)
            store.apply(edit)
            // A workout started meanwhile is the active one, and there is only one, so then nothing is undone.
            offer(before.name, discarded) { if (store.workout.value == null) store.apply(inverse) }
        }

        private fun offer(
            name: String,
            discarded: Boolean,
            undone: () -> Unit,
        ) {
            takeBack = undone
            offered.value = ClosedWorkout(++lastId, name, discarded)
        }
    }
