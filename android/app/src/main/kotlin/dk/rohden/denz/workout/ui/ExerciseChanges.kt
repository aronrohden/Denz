package dk.rohden.denz.workout.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.ExerciseOption
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.workout.AddExercise
import dk.rohden.denz.domain.workout.AddSet
import dk.rohden.denz.domain.workout.CurrentPointer
import dk.rohden.denz.domain.workout.DoNow
import dk.rohden.denz.domain.workout.NoChange
import dk.rohden.denz.domain.workout.RemoveSet
import dk.rohden.denz.domain.workout.ReopenSet
import dk.rohden.denz.domain.workout.ReplaceExercise
import dk.rohden.denz.domain.workout.SkipExercise
import dk.rohden.denz.domain.workout.SkipSet
import dk.rohden.denz.domain.workout.SwitchOption
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutEdit
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutRules
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch

/** A change of the workout that is offered to be taken back. */
@Immutable
data class ChangeUndo(
    val prompt: UndoPrompt,
    val inverse: WorkoutEdit,
    val exerciseEntryId: String,
    /** Whether a completed set of the exercise makes the change final. */
    val endsWithCompletion: Boolean = false,
)

/** The one change that can be taken back at a time. */
internal class OfferedChange {
    private val offered = MutableStateFlow<ChangeUndo?>(null)
    private var lastPromptId = 0L

    val change: StateFlow<ChangeUndo?> = offered.asStateFlow()

    fun offer(
        @StringRes message: Int,
        subject: String,
        inverse: WorkoutEdit,
        exerciseEntryId: String,
        endsWithCompletion: Boolean,
    ) {
        offered.value =
            ChangeUndo(UndoPrompt(++lastPromptId, message, subject), inverse, exerciseEntryId, endsWithCompletion)
    }

    fun take(promptId: Long): ChangeUndo? =
        offered.value?.takeIf { it.prompt.id == promptId }?.also { offered.value = null }

    fun dismiss(promptId: Long) {
        take(promptId)
    }

    fun onSetCompleted(exerciseEntryId: String) {
        val change = offered.value ?: return
        if (change.endsWithCompletion && change.exerciseEntryId == exerciseEntryId) offered.value = null
    }
}

/** Changes what a running workout consists of, never the plan. */
class ExerciseChanges internal constructor(
    private val scope: CoroutineScope,
    private val store: ActiveWorkoutStore,
    private val exercises: ExerciseRepository,
    private val ids: IdGenerator,
    private val dispatcher: CoroutineDispatcher,
    private val values: ValueEditor,
    private val active: () -> Workout?,
    private val reference: () -> WorkoutReference,
) {
    internal val offered = OfferedChange()

    fun doNow(exerciseEntryId: String) {
        offer(exerciseEntryId, DoNow(exerciseEntryId), R.string.workout_done_now)
    }

    fun skipExercise(exerciseEntryId: String) {
        offer(exerciseEntryId, SkipExercise(exerciseEntryId), R.string.workout_exercise_skipped)
    }

    fun switchOption(
        exerciseEntryId: String,
        optionId: String,
    ) {
        val entry = active()?.exercise(exerciseEntryId)?.takeIf { it.optionId != optionId } ?: return
        val option = reference().exercise(entry)?.options?.firstOrNull { it.id == optionId } ?: return
        values.forget(entry)
        offer(
            exerciseEntryId,
            SwitchOption(entry.id, option.id, option.convention),
            R.string.workout_equipment_changed,
            endsWithCompletion = true,
        )
    }

    /** The same exercise with other equipment is a change of equipment, which keeps the targets. */
    fun replace(
        exerciseEntryId: String,
        exerciseId: String,
        optionId: String,
    ) {
        val entry = active()?.exercise(exerciseEntryId) ?: return
        if (entry.exerciseId == exerciseId) {
            switchOption(exerciseEntryId, optionId)
            return
        }
        scope.launch {
            val (exercise, option) = exercises.chosen(exerciseId, optionId, dispatcher) ?: return@launch
            val current = active()?.exercise(exerciseEntryId) ?: return@launch
            val replacement =
                ReplaceExercise.replacement(
                    current,
                    exercise.id,
                    option.id,
                    exercise.trackingType,
                    option.convention,
                    exercise.cooldownSeconds.toDouble(),
                )
            values.forget(current)
            offer(
                exerciseEntryId,
                ReplaceExercise(replacement),
                R.string.workout_exercise_replaced,
                endsWithCompletion = true,
            )
        }
    }

    fun addExercise(
        exerciseId: String,
        optionId: String,
    ) {
        scope.launch {
            val (exercise, option) = exercises.chosen(exerciseId, optionId, dispatcher) ?: return@launch
            val current = active()?.takeIf(WorkoutRules::canAddExercise) ?: return@launch
            val added =
                AddExercise.added(
                    current,
                    exercise.id,
                    option.id,
                    exercise.trackingType,
                    option.convention,
                    exercise.cooldownSeconds.toDouble(),
                    ids::newId,
                )
            store.apply(AddExercise(added))
        }
    }

    /** The new set of an exercise with nothing left to do becomes current. */
    fun addSet(exerciseEntryId: String) {
        values.flush()
        val entry = active()?.exercise(exerciseEntryId) ?: return
        val pointer = CurrentPointer(entry.id).takeUnless { entry.hasPending }
        store.apply(AddSet(entry.id, AddSet.following(entry, ids.newId()), pointer))
    }

    fun skipSet(setId: String) {
        values.flush()
        if (active() != null) store.apply(SkipSet(setOf(setId)))
    }

    fun reopenSet(setId: String) {
        values.flush()
        if (active() != null) store.apply(ReopenSet(setOf(setId)))
    }

    fun removeSet(setId: String) {
        // Stores what was typed first, so that the undo brings it back.
        values.clearDrafts(setId)
        val entry = active()?.entryOfSet(setId) ?: return
        offer(entry.id, RemoveSet(setId), R.string.workout_set_removed)
    }

    fun undo(promptId: Long) {
        val change = offered.take(promptId) ?: return
        val entry = active()?.exercise(change.exerciseEntryId) ?: return
        values.forget(entry)
        store.apply(change.inverse)
    }

    private fun offer(
        exerciseEntryId: String,
        edit: WorkoutEdit,
        @StringRes message: Int,
        endsWithCompletion: Boolean = false,
    ) {
        values.flush()
        val current = active() ?: return
        val entry = current.exercise(exerciseEntryId)
        val inverse = edit.inverse(current)
        if (entry == null || inverse == NoChange) return
        val name =
            reference().let { known ->
                known.option(entry)?.name ?: known.exercise(entry)?.name
            }
        store.apply(edit)
        offered.offer(message, name?.full.orEmpty(), inverse, exerciseEntryId, endsWithCompletion)
    }
}

/** The picked exercise and equipment as stored, or null when either is gone. */
private suspend fun ExerciseRepository.chosen(
    exerciseId: String,
    optionId: String,
    dispatcher: CoroutineDispatcher,
): Pair<Exercise, ExerciseOption>? {
    val exercise = observeByIds(setOf(exerciseId)).flowOn(dispatcher).first().firstOrNull() ?: return null
    return exercise.options.firstOrNull { it.id == optionId }?.let { exercise to it }
}

private fun ValueEditor.forget(entry: WorkoutExercise) {
    entry.sets.forEach { clearDrafts(it.id) }
}
