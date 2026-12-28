package dk.rohden.denz.data.program

import dk.rohden.denz.data.sync.newSyncedMetadata
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanSet
import dk.rohden.denz.domain.program.Session
import java.time.Instant

internal fun newProgram(
    id: String,
    name: String,
    now: Instant,
    changedAt: Instant = now,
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
        nameChangedAt = changedAt,
        lifecycle = Lifecycle.Known.DRAFT.code,
        lifecycleChangedAt = changedAt,
        creditName = null,
        creditNameChangedAt = changedAt,
        defaultKey = null,
        defaultKeyChangedAt = changedAt,
    )
}

internal fun newPhase(
    id: String,
    programId: String,
    position: Int,
    now: Instant,
    changedAt: Instant = now,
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
        programIdChangedAt = changedAt,
        position = position,
        positionChangedAt = changedAt,
        name = null,
        nameChangedAt = changedAt,
        lengthKind = PhaseLength.Once.code,
        lengthKindChangedAt = changedAt,
        repeatCount = null,
        repeatCountChangedAt = changedAt,
        gapDays = 0,
        gapDaysChangedAt = changedAt,
        defaultKey = null,
        defaultKeyChangedAt = changedAt,
    )
}

internal fun newDay(
    id: String,
    programId: String,
    phaseId: String,
    position: Int,
    now: Instant,
    changedAt: Instant = now,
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
        programIdChangedAt = changedAt,
        phaseId = phaseId,
        phaseIdChangedAt = changedAt,
        position = position,
        positionChangedAt = changedAt,
        rest = false,
        restChangedAt = changedAt,
        defaultKey = null,
        defaultKeyChangedAt = changedAt,
    )
}

internal fun newSession(
    id: String,
    programId: String,
    dayId: String,
    position: Int,
    now: Instant,
    changedAt: Instant = now,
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
        programIdChangedAt = changedAt,
        dayId = dayId,
        dayIdChangedAt = changedAt,
        position = position,
        positionChangedAt = changedAt,
        name = null,
        nameChangedAt = changedAt,
        timeOfDayMinutes = null,
        timeOfDayMinutesChangedAt = changedAt,
        defaultKey = null,
        defaultKeyChangedAt = changedAt,
    )
}

/** The rows of a phase with everything in it, under the ids it has. */
internal fun newPhaseRows(
    programId: String,
    phase: Phase,
    position: Int,
    now: Instant,
    changedAt: Instant = now,
): PlanEntities {
    val row =
        newPhase(phase.id, programId, position, now, changedAt).copy(
            name = phase.name,
            lengthKind = phase.length.code,
            repeatCount = (phase.length as? PhaseLength.Repeat)?.count,
            gapDays = phase.gapDays,
        )
    return phase.days.foldIndexed(PlanEntities(phases = listOf(row))) { index, rows, day ->
        rows + newDayRows(programId, phase.id, day, index, now, changedAt)
    }
}

/** The rows of a day with everything in it, under the ids it has. */
internal fun newDayRows(
    programId: String,
    phaseId: String,
    day: Day,
    position: Int,
    now: Instant,
    changedAt: Instant = now,
): PlanEntities {
    val row = newDay(day.id, programId, phaseId, position, now, changedAt).copy(rest = day.rest)
    return day.sessions.foldIndexed(PlanEntities(days = listOf(row))) { index, rows, session ->
        rows + newSessionRows(programId, day.id, session, index, now, changedAt)
    }
}

/** The rows of a session with everything in it, under the ids it has. */
internal fun newSessionRows(
    programId: String,
    dayId: String,
    session: Session,
    position: Int,
    now: Instant,
    changedAt: Instant = now,
): PlanEntities {
    val row =
        newSession(session.id, programId, dayId, position, now, changedAt)
            .copy(name = session.name, timeOfDayMinutes = session.timeOfDayMinutes)
    val blocks =
        session.blocks.mapIndexed {
            index,
            block,
            ->
            newBlock(block, programId, session.id, index, now, changedAt)
        }
    val sets =
        session.blocks.flatMap { block ->
            block.sets.mapIndexed { index, set -> newSet(set, programId, block.id, index, now, changedAt) }
        }
    return PlanEntities(sessions = listOf(row), blocks = blocks, sets = sets)
}

internal fun newBlock(
    block: Block,
    programId: String,
    sessionId: String,
    position: Int,
    now: Instant,
    changedAt: Instant = now,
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
        programIdChangedAt = changedAt,
        sessionId = sessionId,
        sessionIdChangedAt = changedAt,
        position = position,
        positionChangedAt = changedAt,
        exerciseId = block.exerciseId,
        exerciseIdChangedAt = changedAt,
        optionId = block.optionId,
        optionIdChangedAt = changedAt,
        notes = block.notes,
        notesChangedAt = changedAt,
        customised = block.customised,
        customisedChangedAt = changedAt,
        defaultKey = null,
        defaultKeyChangedAt = changedAt,
    )
}

internal fun newSet(
    set: PlanSet,
    programId: String,
    blockId: String,
    position: Int,
    now: Instant,
    changedAt: Instant = now,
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
        programIdChangedAt = changedAt,
        blockId = blockId,
        blockIdChangedAt = changedAt,
        position = position,
        positionChangedAt = changedAt,
        kind = set.kind.code,
        kindChangedAt = changedAt,
        reps = set.reps,
        repsChangedAt = changedAt,
        weightKg = set.weightKg,
        weightKgChangedAt = changedAt,
        durationSeconds = set.durationSeconds,
        durationSecondsChangedAt = changedAt,
        distanceM = set.distanceM,
        distanceMChangedAt = changedAt,
        cooldownSeconds = set.cooldownSeconds,
        cooldownSecondsChangedAt = changedAt,
        defaultKey = null,
        defaultKeyChangedAt = changedAt,
    )
}
