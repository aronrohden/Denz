package dk.rohden.denz.data.workout

import dk.rohden.denz.data.masterdata.metadata
import dk.rohden.denz.data.sync.SyncedMetadata
import dk.rohden.denz.data.sync.SyncedRecord
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.data.sync.deleteRecord
import dk.rohden.denz.data.sync.restoreRecord
import java.time.Instant

/**
 * Writes onto a stored row only what an edit changed between its row [old] and its row [new], so that columns the
 * edit did not touch keep their stored value and stamp.
 */
private class FieldChanges(
    var metadata: SyncedMetadata,
    private val now: Instant,
) {
    fun <T> value(
        old: T,
        new: T,
        stored: T,
    ): T = if (old == new) stored else new

    fun <T> stamp(
        old: T,
        new: T,
        stored: Instant,
    ): Instant {
        val change = changeField(metadata, old, new, stored, now) ?: return stored
        metadata = change.metadata
        return change.changedAt
    }

    /** The stamp of a field that counts as changed now although its value stays. */
    fun restamp(stored: Instant): Instant = stamp(old = false, new = true, stored)
}

/** The stored row after [edit], or null when it changed nothing. */
private fun <E : SyncedRecord> E.changedBy(
    now: Instant,
    edit: E.(FieldChanges) -> E,
    withMetadata: E.(SyncedMetadata) -> E,
): E? {
    val changes = FieldChanges(metadata(), now)
    val changed = edit(changes)
    return if (changes.metadata == metadata()) null else changed.withMetadata(changes.metadata)
}

internal fun WorkoutLogEntity.changed(
    old: WorkoutLogEntity,
    new: WorkoutLogEntity,
    now: Instant,
): WorkoutLogEntity? =
    changedBy(now, { c ->
        copy(
            name = c.value(old.name, new.name, name),
            nameChangedAt = c.stamp(old.name, new.name, nameChangedAt),
            state = c.value(old.state, new.state, state),
            stateChangedAt = c.stamp(old.state, new.state, stateChangedAt),
            finishedAt = c.value(old.finishedAt, new.finishedAt, finishedAt),
            finishedAtChangedAt = c.stamp(old.finishedAt, new.finishedAt, finishedAtChangedAt),
            autoFinishReason = c.value(old.autoFinishReason, new.autoFinishReason, autoFinishReason),
            autoFinishReasonChangedAt =
                c.stamp(old.autoFinishReason, new.autoFinishReason, autoFinishReasonChangedAt),
            reviewPending = c.value(old.reviewPending, new.reviewPending, reviewPending),
            reviewPendingChangedAt = c.stamp(old.reviewPending, new.reviewPending, reviewPendingChangedAt),
            reviewCount = c.value(old.reviewCount, new.reviewCount, reviewCount),
            reviewCountChangedAt = c.stamp(old.reviewCount, new.reviewCount, reviewCountChangedAt),
            lastActivityAt = c.value(old.lastActivityAt, new.lastActivityAt, lastActivityAt),
            lastActivityAtChangedAt = c.stamp(old.lastActivityAt, new.lastActivityAt, lastActivityAtChangedAt),
            ownerInstallId = c.value(old.ownerInstallId, new.ownerInstallId, ownerInstallId),
            ownerInstallIdChangedAt = c.stamp(old.ownerInstallId, new.ownerInstallId, ownerInstallIdChangedAt),
            currentExerciseId = c.value(old.currentExerciseId, new.currentExerciseId, currentExerciseId),
            currentExerciseIdChangedAt =
                c.stamp(old.currentExerciseId, new.currentExerciseId, currentExerciseIdChangedAt),
            gymId = c.value(old.gymId, new.gymId, gymId),
            gymIdChangedAt = c.stamp(old.gymId, new.gymId, gymIdChangedAt),
            gymName = c.value(old.gymName, new.gymName, gymName),
            gymNameChangedAt = c.stamp(old.gymName, new.gymName, gymNameChangedAt),
            note = c.value(old.note, new.note, note),
            noteChangedAt = c.stamp(old.note, new.note, noteChangedAt),
        )
    }) { copy(updatedAt = it.updatedAt, localRevision = it.localRevision) }

internal fun WorkoutExerciseEntity.changed(
    old: WorkoutExerciseEntity,
    new: WorkoutExerciseEntity,
    now: Instant,
): WorkoutExerciseEntity? =
    changedBy(now, { c ->
        copy(
            position = c.value(old.position, new.position, position),
            positionChangedAt = c.stamp(old.position, new.position, positionChangedAt),
            exerciseId = c.value(old.exerciseId, new.exerciseId, exerciseId),
            exerciseIdChangedAt = c.stamp(old.exerciseId, new.exerciseId, exerciseIdChangedAt),
            optionId = c.value(old.optionId, new.optionId, optionId),
            optionIdChangedAt = c.stamp(old.optionId, new.optionId, optionIdChangedAt),
            plannedOptionId = c.value(old.plannedOptionId, new.plannedOptionId, plannedOptionId),
            plannedOptionIdChangedAt =
                c.stamp(old.plannedOptionId, new.plannedOptionId, plannedOptionIdChangedAt),
            blockId = c.value(old.blockId, new.blockId, blockId),
            blockIdChangedAt = c.stamp(old.blockId, new.blockId, blockIdChangedAt),
            trackingType = c.value(old.trackingType, new.trackingType, trackingType),
            trackingTypeChangedAt = c.stamp(old.trackingType, new.trackingType, trackingTypeChangedAt),
            convention = c.value(old.convention, new.convention, convention),
            conventionChangedAt = c.stamp(old.convention, new.convention, conventionChangedAt),
            planNote = c.value(old.planNote, new.planNote, planNote),
            planNoteChangedAt = c.stamp(old.planNote, new.planNote, planNoteChangedAt),
            note = c.value(old.note, new.note, note),
            noteChangedAt = c.stamp(old.note, new.note, noteChangedAt),
        )
    }) { copy(updatedAt = it.updatedAt, localRevision = it.localRevision) }

internal fun WorkoutSetEntity.changed(
    old: WorkoutSetEntity,
    new: WorkoutSetEntity,
    now: Instant,
): WorkoutSetEntity? =
    changedBy(now, { c ->
        copy(
            position = c.value(old.position, new.position, position),
            positionChangedAt = c.stamp(old.position, new.position, positionChangedAt),
            status = c.value(old.status, new.status, status),
            statusChangedAt = c.stamp(old.status, new.status, statusChangedAt),
            reps = c.value(old.reps, new.reps, reps),
            repsChangedAt = c.stamp(old.reps, new.reps, repsChangedAt),
            weightKg = c.value(old.weightKg, new.weightKg, weightKg),
            weightKgChangedAt = c.stamp(old.weightKg, new.weightKg, weightKgChangedAt),
            durationSeconds = c.value(old.durationSeconds, new.durationSeconds, durationSeconds),
            durationSecondsChangedAt =
                c.stamp(old.durationSeconds, new.durationSeconds, durationSecondsChangedAt),
            distanceM = c.value(old.distanceM, new.distanceM, distanceM),
            distanceMChangedAt = c.stamp(old.distanceM, new.distanceM, distanceMChangedAt),
            targetReps = c.value(old.targetReps, new.targetReps, targetReps),
            targetRepsChangedAt = c.stamp(old.targetReps, new.targetReps, targetRepsChangedAt),
            targetWeightKg = c.value(old.targetWeightKg, new.targetWeightKg, targetWeightKg),
            targetWeightKgChangedAt = c.stamp(old.targetWeightKg, new.targetWeightKg, targetWeightKgChangedAt),
            targetDurationSeconds =
                c.value(old.targetDurationSeconds, new.targetDurationSeconds, targetDurationSeconds),
            targetDurationSecondsChangedAt =
                c.stamp(old.targetDurationSeconds, new.targetDurationSeconds, targetDurationSecondsChangedAt),
            targetDistanceM = c.value(old.targetDistanceM, new.targetDistanceM, targetDistanceM),
            targetDistanceMChangedAt =
                c.stamp(old.targetDistanceM, new.targetDistanceM, targetDistanceMChangedAt),
            cooldownSeconds = c.value(old.cooldownSeconds, new.cooldownSeconds, cooldownSeconds),
            cooldownSecondsChangedAt =
                c.stamp(old.cooldownSeconds, new.cooldownSeconds, cooldownSecondsChangedAt),
            completedAt = c.value(old.completedAt, new.completedAt, completedAt),
            completedAtChangedAt = c.stamp(old.completedAt, new.completedAt, completedAtChangedAt),
            note = c.value(old.note, new.note, note),
            noteChangedAt = c.stamp(old.note, new.note, noteChangedAt),
        )
    }) { copy(updatedAt = it.updatedAt, localRevision = it.localRevision) }

/** The five fields of the finish, together, so that an active workout carries nothing of another device's finish. */
internal fun WorkoutLogEntity.restampedActive(at: Instant): WorkoutLogEntity =
    checkNotNull(
        changedBy(at, { c ->
            copy(
                stateChangedAt = c.restamp(stateChangedAt),
                finishedAtChangedAt = c.restamp(finishedAtChangedAt),
                autoFinishReasonChangedAt = c.restamp(autoFinishReasonChangedAt),
                reviewPendingChangedAt = c.restamp(reviewPendingChangedAt),
                reviewCountChangedAt = c.restamp(reviewCountChangedAt),
            )
        }) { copy(updatedAt = it.updatedAt, localRevision = it.localRevision) },
    )

internal fun WorkoutSetEntity.restampedStatus(at: Instant): WorkoutSetEntity =
    checkNotNull(
        changedBy(at, { c -> copy(statusChangedAt = c.restamp(statusChangedAt)) }) {
            copy(updatedAt = it.updatedAt, localRevision = it.localRevision)
        },
    )

/** Deleted at exactly [at], which marks the rows that went together, or restored when [at] is null. */
internal fun WorkoutLogEntity.deletedSince(
    at: Instant?,
    now: Instant,
): WorkoutLogEntity =
    deletion(at, now).let { copy(deletedAt = it.deletedAt, updatedAt = it.updatedAt, localRevision = it.localRevision) }

internal fun WorkoutExerciseEntity.deletedSince(
    at: Instant?,
    now: Instant,
): WorkoutExerciseEntity =
    deletion(at, now).let { copy(deletedAt = it.deletedAt, updatedAt = it.updatedAt, localRevision = it.localRevision) }

internal fun WorkoutSetEntity.deletedSince(
    at: Instant?,
    now: Instant,
): WorkoutSetEntity =
    deletion(at, now).let { copy(deletedAt = it.deletedAt, updatedAt = it.updatedAt, localRevision = it.localRevision) }

private fun SyncedRecord.deletion(
    at: Instant?,
    now: Instant,
): SyncedMetadata =
    if (at == null) restoreRecord(metadata(), now) else deleteRecord(metadata(), now).copy(deletedAt = at)
