package dk.rohden.denz.data.workout

import dk.rohden.denz.data.sync.newSyncedMetadata
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.NOTES_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.PLAN_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.PROGRAM_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.domain.workout.AutoFinishReason
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.domain.workout.ellipsized
import dk.rohden.denz.domain.workout.exerciseDisplayOrder
import dk.rohden.denz.domain.workout.setDisplayOrder
import java.time.Instant

/** Rows that are live, or were tombstoned together with their workout. Sets without their exercise are hidden. */
fun WorkoutRows.toWorkout(): Workout {
    val shownSets = sets.filter { it.deletedAt == null || it.deletedAt == log.deletedAt }.groupBy { it.exerciseEntryId }
    return log.toWorkout(
        exercises
            .filter { it.deletedAt == null || it.deletedAt == log.deletedAt }
            .map { entry ->
                entry.toExercise(shownSets[entry.id].orEmpty().map { it.toSet() }.sortedWith(setDisplayOrder))
            }.sortedWith(exerciseDisplayOrder),
    )
}

private fun WorkoutLogEntity.toWorkout(exercises: List<WorkoutExercise>) =
    Workout(
        id = id,
        occurrence = occurrence(),
        programId = programId,
        name = name.ellipsized(PROGRAM_NAME_MAX_CODE_POINTS),
        programName = programName?.ellipsized(PROGRAM_NAME_MAX_CODE_POINTS),
        phaseName = phaseName?.ellipsized(PLAN_NAME_MAX_CODE_POINTS),
        dayLabel = dayLabel?.ellipsized(PLAN_NAME_MAX_CODE_POINTS),
        startedAt = startedAt,
        zoneId = zoneId,
        state = WorkoutState.fromCode(state),
        finishedAt = finishedAt,
        autoFinishReason = autoFinishReason?.let(AutoFinishReason::fromCode),
        reviewPending = reviewPending,
        reviewCount = reviewCount,
        lastActivityAt = lastActivityAt,
        ownerInstallId = ownerInstallId,
        currentExerciseId = currentExerciseId,
        gymId = gymId,
        gymName = gymName?.ellipsized(PLAN_NAME_MAX_CODE_POINTS),
        note = note?.ellipsized(NOTES_MAX_CODE_POINTS),
        exercises = exercises,
        discardedAt = deletedAt,
        // Only the insert, which also sets the creation time, and Continue here write the owner.
        continuedAt = ownerInstallIdChangedAt.takeIf { it > createdAt },
    )

internal fun WorkoutLogEntity.occurrence(): OccurrenceKey? {
    val run = runId
    val slot = slot()
    val session = sessionId
    return if (run != null && slot != null && session != null) OccurrenceKey(run, slot, session) else null
}

private fun WorkoutLogEntity.slot(): SlotKey? {
    val phase = phaseId
    val day = dayId
    val repeat = iteration
    return if (phase != null && day != null && repeat != null) SlotKey(phase, repeat, day) else null
}

private fun WorkoutExerciseEntity.toExercise(sets: List<WorkoutSet>) =
    WorkoutExercise(
        id = id,
        position = position,
        exerciseId = exerciseId,
        optionId = optionId,
        plannedOptionId = plannedOptionId,
        blockId = blockId,
        trackingType = TrackingType.fromCode(trackingType),
        convention = WeightConvention.fromCode(convention),
        planNote = planNote?.ellipsized(NOTES_MAX_CODE_POINTS),
        note = note?.ellipsized(NOTES_MAX_CODE_POINTS),
        sets = sets,
    )

private fun WorkoutSetEntity.toSet() =
    WorkoutSet(
        id = id,
        position = position,
        kind = SetKind.fromCode(kind),
        status = SetStatus.fromCode(status),
        values = SetValues(reps, weightKg.finite(), durationSeconds.finite(), distanceM.finite()),
        targets =
            SetValues(targetReps, targetWeightKg.finite(), targetDurationSeconds.finite(), targetDistanceM.finite()),
        cooldownSeconds = cooldownSeconds.finite(),
        completedAt = completedAt,
        note = note?.ellipsized(NOTES_MAX_CODE_POINTS),
    )

/** An infinite number from storage cannot be shown, and is taken as none. */
private fun Double?.finite(): Double? = this?.takeIf { it.isFinite() }

internal fun Workout.toLogEntity(now: Instant): WorkoutLogEntity {
    val metadata = newSyncedMetadata(id, now)
    return WorkoutLogEntity(
        id = id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = discardedAt,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
        programId = programId,
        programIdChangedAt = now,
        runId = occurrence?.runId,
        runIdChangedAt = now,
        phaseId = occurrence?.slot?.phaseId,
        phaseIdChangedAt = now,
        dayId = occurrence?.slot?.dayId,
        dayIdChangedAt = now,
        sessionId = occurrence?.sessionId,
        sessionIdChangedAt = now,
        iteration = occurrence?.slot?.iteration,
        iterationChangedAt = now,
        name = name,
        nameChangedAt = now,
        programName = programName,
        programNameChangedAt = now,
        phaseName = phaseName,
        phaseNameChangedAt = now,
        dayLabel = dayLabel,
        dayLabelChangedAt = now,
        startedAt = startedAt,
        startedAtChangedAt = now,
        zoneId = zoneId,
        zoneIdChangedAt = now,
        state = state.code,
        stateChangedAt = now,
        finishedAt = finishedAt,
        finishedAtChangedAt = now,
        autoFinishReason = autoFinishReason?.code,
        autoFinishReasonChangedAt = now,
        reviewPending = reviewPending,
        reviewPendingChangedAt = now,
        reviewCount = reviewCount,
        reviewCountChangedAt = now,
        lastActivityAt = lastActivityAt,
        lastActivityAtChangedAt = now,
        ownerInstallId = ownerInstallId,
        ownerInstallIdChangedAt = now,
        currentExerciseId = currentExerciseId,
        currentExerciseIdChangedAt = now,
        gymId = gymId,
        gymIdChangedAt = now,
        gymName = gymName,
        gymNameChangedAt = now,
        note = note,
        noteChangedAt = now,
    )
}

internal fun WorkoutExercise.toEntity(
    workoutId: String,
    now: Instant,
): WorkoutExerciseEntity {
    val metadata = newSyncedMetadata(id, now)
    return WorkoutExerciseEntity(
        id = id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = null,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
        workoutId = workoutId,
        workoutIdChangedAt = now,
        position = position,
        positionChangedAt = now,
        exerciseId = exerciseId,
        exerciseIdChangedAt = now,
        optionId = optionId,
        optionIdChangedAt = now,
        plannedOptionId = plannedOptionId,
        plannedOptionIdChangedAt = now,
        blockId = blockId,
        blockIdChangedAt = now,
        trackingType = trackingType.code,
        trackingTypeChangedAt = now,
        convention = convention.code,
        conventionChangedAt = now,
        planNote = planNote,
        planNoteChangedAt = now,
        note = note,
        noteChangedAt = now,
    )
}

internal fun WorkoutSet.toEntity(
    workoutId: String,
    exerciseEntryId: String,
    now: Instant,
): WorkoutSetEntity {
    val metadata = newSyncedMetadata(id, now)
    return WorkoutSetEntity(
        id = id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = null,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
        workoutId = workoutId,
        workoutIdChangedAt = now,
        exerciseEntryId = exerciseEntryId,
        exerciseEntryIdChangedAt = now,
        position = position,
        positionChangedAt = now,
        kind = kind.code,
        kindChangedAt = now,
        status = status.code,
        statusChangedAt = now,
        reps = values.reps,
        repsChangedAt = now,
        weightKg = values.weightKg,
        weightKgChangedAt = now,
        durationSeconds = values.durationSeconds,
        durationSecondsChangedAt = now,
        distanceM = values.distanceM,
        distanceMChangedAt = now,
        targetReps = targets.reps,
        targetRepsChangedAt = now,
        targetWeightKg = targets.weightKg,
        targetWeightKgChangedAt = now,
        targetDurationSeconds = targets.durationSeconds,
        targetDurationSecondsChangedAt = now,
        targetDistanceM = targets.distanceM,
        targetDistanceMChangedAt = now,
        cooldownSeconds = cooldownSeconds,
        cooldownSecondsChangedAt = now,
        completedAt = completedAt,
        completedAtChangedAt = now,
        note = note,
        noteChangedAt = now,
    )
}
