package dk.rohden.denz.logdetail.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.designsystem.DraftKey
import dk.rohden.denz.designsystem.MessagePrompt
import dk.rohden.denz.designsystem.SetDraft
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.PrefillRules
import dk.rohden.denz.domain.workout.RequiredValues
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Volume
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.domain.workout.with

@Immutable
data class LogSetModel(
    val id: String,
    /** The number among the working sets; null for a warm-up. */
    val number: Int?,
    val status: SetProgress,
    val values: SetValues,
    val note: String? = null,
    /** Only where the plan's target applies. */
    val target: SetValues? = null,
    /** False for a set stored in a way this version cannot read. */
    val editable: Boolean = false,
    /** The values that can be typed. */
    val fields: List<SetField> = emptyList(),
    /** What the fields show: the stored values, or what marking it completed would log. */
    val shown: SetValues = values,
    val drafts: Map<SetField, SetDraft> = emptyMap(),
    /** The required values that keep it from being marked completed. */
    val missing: List<SetField> = emptyList(),
)

@Immutable
data class LogExerciseModel(
    val id: String,
    /** Null when the exercise is gone. */
    val name: ExerciseName?,
    val assisted: Boolean,
    val sets: List<LogSetModel>,
    val planNote: String? = null,
    val note: String? = null,
    val status: ExerciseStatus = ExerciseStatus.PENDING,
    val editable: Boolean = false,
    val canAddSet: Boolean = false,
)

@Immutable
data class LogDetailUiState(
    val loaded: Boolean = false,
    /** The workout is discarded. */
    val gone: Boolean = false,
    /** It is the workout this device runs, which is shown on the workout screen instead. */
    val activeId: String? = null,
    val name: String = "",
    /** The program, phase and day it was planned in, those there are. */
    val planNames: List<String> = emptyList(),
    val startedAtMillis: Long? = null,
    /** The zone it was started in, which its date and time are shown in. */
    val zoneId: String = "",
    val durationSeconds: Double? = null,
    /** How it ended; null while it has not. */
    val outcome: WorkoutState.Known? = null,
    /** The copy of the gym's name, which outlives the gym. */
    val gymName: String? = null,
    val volume: Volume? = null,
    val exercises: List<LogExerciseModel> = emptyList(),
    val weightUnit: WeightUnit = WeightUnit.KG,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
    val note: String? = null,
    val editable: Boolean = false,
    /** It is active on another install. */
    val inProgress: Boolean = false,
    /** It can be taken over, as this device runs no workout of its own. */
    val canContinue: Boolean = false,
    /** Set while the note of an auto-finish is to be reviewed. */
    val skippedByAutoFinish: Int? = null,
    val canSaveAsSession: Boolean = false,
    /** The program saved from it just now. */
    val savedProgramId: String? = null,
    val undo: UndoPrompt? = null,
    val message: MessagePrompt? = null,
) {
    val units: UnitDefaults get() = UnitDefaults(weightUnit, distanceUnit)
}

/** The values the fields of [set] show: stored or else prefilled from the workout, with what is typed. */
internal fun shownValues(
    exercise: WorkoutExercise,
    set: WorkoutSet,
    drafts: Map<DraftKey, SetDraft>,
): SetValues {
    val stored =
        if (set.status == SetStatus.Known.COMPLETED) {
            set.values
        } else {
            RequiredValues.recorded(exercise, PrefillRules.prefill(exercise).getValue(set.id))
        }
    return RequiredValues.fields(exercise).fold(stored) { values, field ->
        drafts[DraftKey(set.id, field)]?.let { values.with(field, it.value) } ?: values
    }
}
