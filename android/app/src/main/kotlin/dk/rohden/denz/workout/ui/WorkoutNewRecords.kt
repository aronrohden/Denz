package dk.rohden.denz.workout.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.records.LiveKeyRecords
import dk.rohden.denz.domain.records.recordKey
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.records.ui.ShownRecord
import dk.rohden.denz.records.ui.shown
import dk.rohden.denz.records.ui.shownRecords
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A new record to celebrate, once. */
@Immutable
data class PbCelebration(
    val id: Long,
    val setId: String,
    val record: ShownRecord,
    val convention: WeightConvention,
    /** In full, and null when the exercise is gone. */
    val exerciseName: String?,
)

/** A set completed with SET DONE on the screen. */
internal data class FreshSet(
    val id: Long,
    val setId: String,
)

/** Which set's new record is still to be celebrated. */
class NewRecordCelebration {
    private val completed = MutableStateFlow<FreshSet?>(null)
    private var completions = 0L

    internal val fresh: StateFlow<FreshSet?> = completed.asStateFlow()

    internal fun setDone(setId: String) {
        completed.value = FreshSet(++completions, setId)
    }

    /** Leaves nothing to celebrate, also not later. */
    internal fun clear() {
        completed.value = null
    }

    fun shown(id: Long) {
        completed.update { it?.takeIf { set -> set.id != id } }
    }

    /** What to celebrate while [state] is shown for [workout]. */
    internal fun of(
        set: FreshSet,
        workout: Workout,
        reference: WorkoutReference,
        state: WorkoutUiState,
    ): PbCelebration? {
        val exercise = state.exercises.firstOrNull { entry -> entry.sets.any { it.id == set.setId } }
        val references = exercise?.sets?.firstOrNull { it.id == set.setId }?.references
        val record = references?.beaten?.firstOrNull()
        val convention = references?.pb?.convention
        if (record != null && convention != null) {
            return PbCelebration(set.id, set.setId, record, convention, exercise.name?.full)
        }
        // Judged once: what only later turns out to be a record, as after a sync, is not celebrated.
        val judged =
            workout.set(set.setId)?.status == SetStatus.Known.COMPLETED &&
                workout.entryOfSet(set.setId)?.recordKey in reference.timelines
        if (judged) completed.compareAndSet(set, null)
        return null
    }
}

/** The badges of the sets of an exercise that is not the current one, whose sets are compared with nothing. */
internal fun WorkoutExerciseModel.withNewRecords(records: LiveKeyRecords?): WorkoutExerciseModel {
    if (records == null || records.beaten.isEmpty()) return this
    // The details list every record; without a main one the line shows the badge only.
    val all = shownRecords(records.records)?.copy(main = null)
    return copy(
        sets =
            sets.map { set ->
                val beaten = records.beatenBy(set.id)
                if (beaten.isEmpty()) set else set.copy(references = SetReferences(pb = all, beaten = beaten))
            },
    )
}

internal fun LiveKeyRecords?.beatenBy(setId: String): List<ShownRecord> =
    this
        ?.beaten
        ?.get(setId)
        .orEmpty()
        .map { it.shown() }
