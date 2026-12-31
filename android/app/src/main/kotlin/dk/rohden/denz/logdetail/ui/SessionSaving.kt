package dk.rohden.denz.logdetail.ui

import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.R
import dk.rohden.denz.data.program.PlanWriter
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.workout.SessionFromWorkout
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val SAVED_PROGRAM = "savedProgramId"

/** Saves a quick workout as a new draft program; no other plan is touched. */
class SessionSaving internal constructor(
    private val savedState: SavedStateHandle,
    private val scope: CoroutineScope,
    private val planWriter: PlanWriter,
    private val ids: IdGenerator,
    private val offers: LogOffers,
    /** The workout to save, with what was typed on the screen. */
    private val current: () -> Workout?,
) {
    private val rejected = MutableStateFlow(false)
    private var saving: Job? = null

    internal val savedProgramId = savedState.getStateFlow<String?>(SAVED_PROGRAM, null)

    /** True from a rejected write until [failureShown]. */
    internal val failed = rejected.asStateFlow()

    fun save() {
        if (saving?.isActive == true || savedProgramId.value != null) return
        val program = current()?.takeIf(::canSave)?.let { SessionFromWorkout.program(it, ids::newId) } ?: return
        saving =
            scope.launch {
                if (planWriter.add(program).await()) {
                    savedState[SAVED_PROGRAM] = program.id
                    offers.offer(R.string.workout_saved_as_session, program.name) {
                        savedState[SAVED_PROGRAM] = null
                        planWriter.delete(program.id)
                    }
                } else {
                    rejected.value = true
                }
            }
    }

    internal fun failureShown() {
        rejected.value = false
    }

    companion object {
        /** A finished quick workout with something completed in it. */
        internal fun canSave(workout: Workout): Boolean =
            workout.isQuick &&
                (workout.state == WorkoutState.Known.COMPLETED || workout.state == WorkoutState.Known.AUTO_FINISHED) &&
                SessionFromWorkout.canPlan(workout)
    }
}
