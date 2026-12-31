package dk.rohden.denz.workout.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.CurrentRules
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.PrefillRules
import dk.rohden.denz.domain.workout.RequiredValues
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.StatusRules
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.with

/** A field whose typed text is not stored. */
@Immutable
data class SetDraft(
    val text: String,
    /** Null for an empty field, which is only missing. */
    val error: SetInputError? = null,
)

data class DraftKey(
    val setId: String,
    val field: SetField,
)

@Immutable
data class WorkoutSetModel(
    val id: String,
    /** The number among the working sets; null for a warm-up. */
    val number: Int?,
    val status: SetProgress,
    /** The logged values, or the prefilled ones while pending. */
    val values: SetValues,
    /** The fields that can be edited, empty for a set that is read-only. */
    val fields: List<SetField> = emptyList(),
    val drafts: Map<SetField, SetDraft> = emptyMap(),
)

@Immutable
data class WorkoutExerciseModel(
    val id: String,
    /** Null when the exercise is gone. */
    val name: ExerciseName?,
    val sets: List<WorkoutSetModel>,
    val status: ExerciseStatus = ExerciseStatus.PENDING,
    val completedSets: Int = 0,
    val workingSets: Int = 0,
    /** Stored by a newer app version in a way this one cannot read. */
    val readOnly: Boolean = false,
    val assisted: Boolean = false,
)

/** What the pinned button does. */
@Immutable
sealed interface PrimaryAction {
    data class SetDone(
        val setId: String,
        /** The required values that are empty or invalid; SET DONE waits for them. */
        val missing: List<SetField> = emptyList(),
        val readOnly: Boolean = false,
        val assisted: Boolean = false,
    ) : PrimaryAction

    data object Finish : PrimaryAction
}

@Immutable
data class WorkoutUiState(
    val loaded: Boolean = false,
    /** The workout is not the active one any more. */
    val gone: Boolean = false,
    /** It left because the user finished it here. */
    val finished: Boolean = false,
    val name: String = "",
    val canRename: Boolean = false,
    val exercises: List<WorkoutExerciseModel> = emptyList(),
    val currentExerciseId: String? = null,
    val primary: PrimaryAction = PrimaryAction.Finish,
    val canUndoSet: Boolean = false,
    val weightUnit: WeightUnit = WeightUnit.KG,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
) {
    val units: UnitDefaults get() = UnitDefaults(weightUnit, distanceUnit)
}

/** The values [set] shows: what is stored on it, or else what is prefilled, without what a draft holds back. */
internal fun shownValues(
    exercise: WorkoutExercise,
    set: WorkoutSet,
    prefill: Map<String, SetValues>,
    drafts: Map<DraftKey, SetDraft>,
): SetValues {
    val stored =
        when (set.status) {
            SetStatus.Known.PENDING -> RequiredValues.recorded(exercise, prefill.getValue(set.id))
            SetStatus.Known.COMPLETED -> set.values
            else -> prefill.getValue(set.id)
        }
    return RequiredValues.fields(exercise).fold(stored) { values, field ->
        if (DraftKey(set.id, field) in drafts) values.with(field, null) else values
    }
}

internal fun workoutUiState(
    workout: Workout,
    library: List<Exercise>,
    units: UnitDefaults,
    drafts: Map<DraftKey, SetDraft>,
): WorkoutUiState {
    val byId = library.associateBy { it.id }
    val current = CurrentRules.currentExercise(workout)
    val currentSet = CurrentRules.currentSet(workout)
    val exercises = workout.exercises.map { it.toModel(byId[it.exerciseId], current?.id, currentSet?.id, drafts) }
    return WorkoutUiState(
        loaded = true,
        name = workout.name,
        canRename = workout.isQuick,
        exercises = exercises,
        currentExerciseId = current?.id,
        primary = primaryAction(current, currentSet, drafts),
        weightUnit = units.weightUnit,
        distanceUnit = units.distanceUnit,
    )
}

private fun primaryAction(
    exercise: WorkoutExercise?,
    set: WorkoutSet?,
    drafts: Map<DraftKey, SetDraft>,
): PrimaryAction {
    if (exercise == null || set == null) return PrimaryAction.Finish
    val shown = shownValues(exercise, set, PrefillRules.prefill(exercise), drafts)
    return PrimaryAction.SetDone(
        setId = set.id,
        missing = RequiredValues.missing(exercise, shown),
        readOnly = exercise.readOnly,
        assisted = exercise.assisted,
    )
}

private val WorkoutExercise.assisted: Boolean get() = convention == WeightConvention.Known.ASSISTED

private fun WorkoutExercise.toModel(
    known: Exercise?,
    currentEntryId: String?,
    currentSetId: String?,
    drafts: Map<DraftKey, SetDraft>,
): WorkoutExerciseModel {
    val prefill = PrefillRules.prefill(this)
    val fields = RequiredValues.fields(this)
    var number = 0
    val working = sets.filter { it.kind != SetKind.Known.WARMUP }
    return WorkoutExerciseModel(
        id = id,
        name = known?.let { exercise -> exercise.options.firstOrNull { it.id == optionId }?.name ?: exercise.name },
        sets =
            sets.map { set ->
                val editable = !readOnly && !set.readOnly && set.status != SetStatus.Known.SKIPPED
                WorkoutSetModel(
                    id = set.id,
                    number = if (set.kind == SetKind.Known.WARMUP) null else ++number,
                    status = StatusRules.set(set, currentSetId),
                    values =
                        if (readOnly) {
                            prefill.getValue(set.id)
                        } else {
                            shownValues(this, set, prefill, drafts)
                        },
                    fields = if (editable) fields else emptyList(),
                    drafts =
                        fields
                            .mapNotNull { field -> drafts[DraftKey(set.id, field)]?.let { field to it } }
                            .toMap(),
                )
            },
        status = StatusRules.exercise(this, currentEntryId),
        completedSets = working.count { it.status == SetStatus.Known.COMPLETED },
        workingSets = working.size,
        readOnly = readOnly,
        assisted = assisted,
    )
}
