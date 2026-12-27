package dk.rohden.denz.testing

import dk.rohden.denz.data.program.ProgramBlockEntity
import dk.rohden.denz.data.program.ProgramDayEntity
import dk.rohden.denz.data.program.ProgramEntity
import dk.rohden.denz.data.program.ProgramPhaseEntity
import dk.rohden.denz.data.program.ProgramSessionEntity
import dk.rohden.denz.data.program.ProgramSetEntity
import dk.rohden.denz.data.program.newDay
import dk.rohden.denz.data.program.newPhase
import dk.rohden.denz.data.program.newProgram
import dk.rohden.denz.data.program.newSession
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW

fun programRow(
    id: String,
    name: String,
    lifecycle: String = "draft",
): ProgramEntity = newProgram(id, name, NOW).copy(lifecycle = lifecycle)

fun phaseRow(
    id: String,
    programId: String,
    position: Int = 0,
    name: String? = null,
): ProgramPhaseEntity = newPhase(id, programId, position, NOW).copy(name = name)

fun dayRow(
    id: String,
    programId: String,
    phaseId: String,
    position: Int = 0,
    rest: Boolean = false,
): ProgramDayEntity = newDay(id, programId, phaseId, position, NOW).copy(rest = rest)

fun sessionRow(
    id: String,
    programId: String,
    dayId: String,
    position: Int = 0,
    name: String? = null,
): ProgramSessionEntity = newSession(id, programId, dayId, position, NOW).copy(name = name)

fun blockRow(
    id: String,
    programId: String,
    sessionId: String,
    exerciseId: String,
    position: Int = 0,
): ProgramBlockEntity =
    ProgramBlockEntity(
        id = id,
        createdAt = NOW,
        updatedAt = NOW,
        deletedAt = null,
        localRevision = 1,
        programId = programId,
        programIdChangedAt = NOW,
        sessionId = sessionId,
        sessionIdChangedAt = NOW,
        position = position,
        positionChangedAt = NOW,
        exerciseId = exerciseId,
        exerciseIdChangedAt = NOW,
        optionId = null,
        optionIdChangedAt = NOW,
        notes = null,
        notesChangedAt = NOW,
        customised = false,
        customisedChangedAt = NOW,
        defaultKey = null,
        defaultKeyChangedAt = NOW,
    )

fun setRow(
    id: String,
    programId: String,
    blockId: String,
    position: Int = 0,
): ProgramSetEntity =
    ProgramSetEntity(
        id = id,
        createdAt = NOW,
        updatedAt = NOW,
        deletedAt = null,
        localRevision = 1,
        programId = programId,
        programIdChangedAt = NOW,
        blockId = blockId,
        blockIdChangedAt = NOW,
        position = position,
        positionChangedAt = NOW,
        kind = "working",
        kindChangedAt = NOW,
        reps = 8,
        repsChangedAt = NOW,
        weightKg = 60.0,
        weightKgChangedAt = NOW,
        durationSeconds = null,
        durationSecondsChangedAt = NOW,
        distanceM = null,
        distanceMChangedAt = NOW,
        cooldownSeconds = null,
        cooldownSecondsChangedAt = NOW,
        defaultKey = null,
        defaultKeyChangedAt = NOW,
    )
