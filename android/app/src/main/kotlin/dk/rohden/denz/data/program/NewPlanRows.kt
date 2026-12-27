package dk.rohden.denz.data.program

import dk.rohden.denz.data.sync.newSyncedMetadata
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanSet
import java.time.Instant

internal fun newProgram(
    id: String,
    name: String,
    now: Instant,
): ProgramEntity {
    val metadata = newSyncedMetadata(id, now)
    return ProgramEntity(
        id = metadata.id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = metadata.deletedAt,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
        name = name,
        nameChangedAt = now,
        lifecycle = Lifecycle.Known.DRAFT.code,
        lifecycleChangedAt = now,
        creditName = null,
        creditNameChangedAt = now,
        defaultKey = null,
        defaultKeyChangedAt = now,
    )
}

internal fun newPhase(
    id: String,
    programId: String,
    position: Int,
    now: Instant,
): ProgramPhaseEntity {
    val metadata = newSyncedMetadata(id, now)
    return ProgramPhaseEntity(
        id = metadata.id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = metadata.deletedAt,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
        programId = programId,
        programIdChangedAt = now,
        position = position,
        positionChangedAt = now,
        name = null,
        nameChangedAt = now,
        lengthKind = PhaseLength.Once.code,
        lengthKindChangedAt = now,
        repeatCount = null,
        repeatCountChangedAt = now,
        gapDays = 0,
        gapDaysChangedAt = now,
        defaultKey = null,
        defaultKeyChangedAt = now,
    )
}

internal fun newDay(
    id: String,
    programId: String,
    phaseId: String,
    position: Int,
    now: Instant,
): ProgramDayEntity {
    val metadata = newSyncedMetadata(id, now)
    return ProgramDayEntity(
        id = metadata.id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = metadata.deletedAt,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
        programId = programId,
        programIdChangedAt = now,
        phaseId = phaseId,
        phaseIdChangedAt = now,
        position = position,
        positionChangedAt = now,
        rest = false,
        restChangedAt = now,
        defaultKey = null,
        defaultKeyChangedAt = now,
    )
}

internal fun newSession(
    id: String,
    programId: String,
    dayId: String,
    position: Int,
    now: Instant,
): ProgramSessionEntity {
    val metadata = newSyncedMetadata(id, now)
    return ProgramSessionEntity(
        id = metadata.id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = metadata.deletedAt,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
        programId = programId,
        programIdChangedAt = now,
        dayId = dayId,
        dayIdChangedAt = now,
        position = position,
        positionChangedAt = now,
        name = null,
        nameChangedAt = now,
        timeOfDayMinutes = null,
        timeOfDayMinutesChangedAt = now,
        defaultKey = null,
        defaultKeyChangedAt = now,
    )
}

/** The rows of a phase with everything in it, under the ids it has. */
internal fun newPhaseRows(
    programId: String,
    phase: Phase,
    position: Int,
    now: Instant,
): PlanEntities {
    val row =
        newPhase(phase.id, programId, position, now).copy(
            name = phase.name,
            lengthKind = phase.length.code,
            repeatCount = (phase.length as? PhaseLength.Repeat)?.count,
            gapDays = phase.gapDays,
        )
    val days =
        phase.days.mapIndexed {
            index,
            day,
            ->
            newDay(day.id, programId, phase.id, index, now).copy(rest = day.rest)
        }
    val sessions =
        phase.days.flatMap { day ->
            day.sessions.mapIndexed { index, session ->
                newSession(session.id, programId, day.id, index, now)
                    .copy(name = session.name, timeOfDayMinutes = session.timeOfDayMinutes)
            }
        }
    val planned = phase.days.flatMap { it.sessions }
    val blocks =
        planned.flatMap { session ->
            session.blocks.mapIndexed { index, block -> newBlock(block, programId, session.id, index, now) }
        }
    val sets =
        planned.flatMap { it.blocks }.flatMap { block ->
            block.sets.mapIndexed { index, set -> newSet(set, programId, block.id, index, now) }
        }
    return PlanEntities(listOf(row), days, sessions, blocks, sets)
}

private fun newBlock(
    block: Block,
    programId: String,
    sessionId: String,
    position: Int,
    now: Instant,
): ProgramBlockEntity {
    val metadata = newSyncedMetadata(block.id, now)
    return ProgramBlockEntity(
        id = metadata.id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = metadata.deletedAt,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
        programId = programId,
        programIdChangedAt = now,
        sessionId = sessionId,
        sessionIdChangedAt = now,
        position = position,
        positionChangedAt = now,
        exerciseId = block.exerciseId,
        exerciseIdChangedAt = now,
        optionId = block.optionId,
        optionIdChangedAt = now,
        notes = block.notes,
        notesChangedAt = now,
        customised = block.customised,
        customisedChangedAt = now,
        defaultKey = null,
        defaultKeyChangedAt = now,
    )
}

private fun newSet(
    set: PlanSet,
    programId: String,
    blockId: String,
    position: Int,
    now: Instant,
): ProgramSetEntity {
    val metadata = newSyncedMetadata(set.id, now)
    return ProgramSetEntity(
        id = metadata.id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = metadata.deletedAt,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
        programId = programId,
        programIdChangedAt = now,
        blockId = blockId,
        blockIdChangedAt = now,
        position = position,
        positionChangedAt = now,
        kind = set.kind.code,
        kindChangedAt = now,
        reps = set.reps,
        repsChangedAt = now,
        weightKg = set.weightKg,
        weightKgChangedAt = now,
        durationSeconds = set.durationSeconds,
        durationSecondsChangedAt = now,
        distanceM = set.distanceM,
        distanceMChangedAt = now,
        cooldownSeconds = set.cooldownSeconds,
        cooldownSecondsChangedAt = now,
        defaultKey = null,
        defaultKeyChangedAt = now,
    )
}
