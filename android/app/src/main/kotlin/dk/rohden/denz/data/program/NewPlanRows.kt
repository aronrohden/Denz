package dk.rohden.denz.data.program

import dk.rohden.denz.data.sync.newSyncedMetadata
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.PhaseLength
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
