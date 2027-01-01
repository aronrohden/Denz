package dk.rohden.denz.notifications.pinned

import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.domain.workout.WorkoutEdit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** An Undo the workout screen of [workoutId] has yet to offer. */
data class PendingUndo(
    val workoutId: String,
    val inverse: WorkoutEdit,
)

/** What the user does with the session on this device, which brings a swiped away card back. */
@Singleton
class SessionInteractions
    @Inject
    constructor(
        private val dismissal: PinnedDismissal,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        private val undo = MutableStateFlow<PendingUndo?>(null)

        /** The Undo of a set logged from the card, until the workout screen takes it. */
        val pendingUndo: StateFlow<PendingUndo?> = undo.asStateFlow()

        /** For the workout screen being opened and for an edit the user made. Never for one made in the background. */
        fun signal() {
            scope.launch { dismissal.clear() }
        }

        fun offerUndo(
            workoutId: String,
            inverse: WorkoutEdit,
        ) {
            undo.value = PendingUndo(workoutId, inverse)
        }

        fun takeUndo(workoutId: String): WorkoutEdit? =
            undo
                .getAndUpdate { it?.takeUnless { pending -> pending.workoutId == workoutId } }
                ?.takeIf { it.workoutId == workoutId }
                ?.inverse
    }
