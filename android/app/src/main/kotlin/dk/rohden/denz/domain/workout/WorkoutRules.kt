package dk.rohden.denz.domain.workout

import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.program.isStoredDistance
import dk.rohden.denz.domain.program.isStoredReps
import dk.rohden.denz.domain.program.isStoredTime
import dk.rohden.denz.domain.program.isStoredWeight
import dk.rohden.denz.domain.program.validateNotes
import dk.rohden.denz.domain.program.validateProgramName

/** The limits of a workout equal those of a planned session, so a workout can always be saved as one. */
object WorkoutRules {
    const val MAX_EXERCISES = 40
    const val MAX_SETS = 50
    const val MACHINE_NOTE_MAX_CODE_POINTS = 200

    fun canAddExercise(workout: Workout): Boolean = workout.exercises.size < MAX_EXERCISES

    fun canAddSet(exercise: WorkoutExercise): Boolean = exercise.sets.size < MAX_SETS

    /** The trimmed name, which has 1 to 60 code points. */
    fun validateName(input: String): NameResult = validateProgramName(input)

    /** A note of a workout, exercise or set, kept as typed. */
    fun isValidNote(note: String?): Boolean = note == null || validateNotes(note) is NameResult.Valid

    fun isValidMachineNote(note: String): Boolean =
        isValidNote(note) && note.codePointCount(0, note.length) <= MACHINE_NOTE_MAX_CODE_POINTS

    fun isValid(values: SetValues): Boolean =
        values.reps?.let(::isStoredReps) != false &&
            values.weightKg?.let(::isStoredWeight) != false &&
            values.durationSeconds?.let(::isStoredTime) != false &&
            values.distanceM?.let(::isStoredDistance) != false

    /** Only what changes has to be valid, so that an invalid synced value never keeps the others from being fixed. */
    fun isValidChange(
        before: SetValues,
        after: SetValues,
    ): Boolean = SetField.entries.all { before[it] == after[it] || isValid(SetValues().with(it, after[it])) }

    /** [values] without those that are out of range. */
    fun validOnly(values: SetValues): SetValues =
        SetField.entries.fold(values) { kept, field ->
            if (isValid(SetValues().with(field, values[field]))) kept else kept.with(field, null)
        }
}

/** A stored text that is over its limit, cut for display. */
fun String.ellipsized(maxCodePoints: Int): String =
    if (codePointCount(0, length) <= maxCodePoints) {
        this
    } else {
        substring(0, offsetByCodePoints(0, maxCodePoints - 1)) + "…"
    }
