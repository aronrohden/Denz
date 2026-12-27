package dk.rohden.denz.data.program

import dk.rohden.denz.data.masterdata.metadata
import dk.rohden.denz.data.sync.changeField
import java.time.Instant

internal fun ProgramBlockEntity.withPosition(
    position: Int,
    now: Instant,
) = changeField(metadata(), this.position, position, positionChangedAt, now)?.let {
    withMetadata(it.metadata).copy(position = position, positionChangedAt = it.changedAt)
} ?: this

internal fun ProgramBlockEntity.withExercise(
    exerciseId: String,
    optionId: String?,
    now: Instant,
): ProgramBlockEntity {
    val exercise =
        changeField(metadata(), this.exerciseId, exerciseId, exerciseIdChangedAt, now)?.let {
            withMetadata(it.metadata).copy(exerciseId = exerciseId, exerciseIdChangedAt = it.changedAt)
        } ?: this
    return changeField(exercise.metadata(), exercise.optionId, optionId, exercise.optionIdChangedAt, now)?.let {
        exercise.withMetadata(it.metadata).copy(optionId = optionId, optionIdChangedAt = it.changedAt)
    } ?: exercise
}

internal fun ProgramBlockEntity.withCustomised(
    customised: Boolean,
    now: Instant,
) = changeField(metadata(), this.customised, customised, customisedChangedAt, now)?.let {
    withMetadata(it.metadata).copy(customised = customised, customisedChangedAt = it.changedAt)
} ?: this

internal fun ProgramBlockEntity.withNotes(
    notes: String?,
    now: Instant,
) = changeField(metadata(), this.notes, notes, notesChangedAt, now)?.let {
    withMetadata(it.metadata).copy(notes = notes, notesChangedAt = it.changedAt)
} ?: this

internal fun ProgramSetEntity.withCooldown(
    seconds: Double?,
    now: Instant,
) = changeField(metadata(), cooldownSeconds, seconds, cooldownSecondsChangedAt, now)?.let {
    withMetadata(it.metadata).copy(cooldownSeconds = seconds, cooldownSecondsChangedAt = it.changedAt)
} ?: this

internal fun ProgramSetEntity.withReps(
    reps: Int?,
    now: Instant,
) = changeField(metadata(), this.reps, reps, repsChangedAt, now)?.let {
    withMetadata(it.metadata).copy(reps = reps, repsChangedAt = it.changedAt)
} ?: this

internal fun ProgramSetEntity.withWeight(
    weightKg: Double?,
    now: Instant,
) = changeField(metadata(), this.weightKg, weightKg, weightKgChangedAt, now)?.let {
    withMetadata(it.metadata).copy(weightKg = weightKg, weightKgChangedAt = it.changedAt)
} ?: this

internal fun ProgramSetEntity.withDuration(
    seconds: Double?,
    now: Instant,
) = changeField(metadata(), durationSeconds, seconds, durationSecondsChangedAt, now)?.let {
    withMetadata(it.metadata).copy(durationSeconds = seconds, durationSecondsChangedAt = it.changedAt)
} ?: this

internal fun ProgramSetEntity.withDistance(
    metres: Double?,
    now: Instant,
) = changeField(metadata(), distanceM, metres, distanceMChangedAt, now)?.let {
    withMetadata(it.metadata).copy(distanceM = metres, distanceMChangedAt = it.changedAt)
} ?: this
