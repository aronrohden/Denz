package dk.rohden.denz.data.program

import dk.rohden.denz.data.masterdata.metadata
import dk.rohden.denz.data.sync.SyncedMetadata
import dk.rohden.denz.data.sync.SyncedRecord

/** Rows of the tables below a program. */
internal data class PlanEntities(
    val phases: List<ProgramPhaseEntity> = emptyList(),
    val days: List<ProgramDayEntity> = emptyList(),
    val sessions: List<ProgramSessionEntity> = emptyList(),
    val blocks: List<ProgramBlockEntity> = emptyList(),
    val sets: List<ProgramSetEntity> = emptyList(),
) {
    /** The live row [rootId] and the live rows below it. */
    fun liveSubtree(rootId: String): PlanEntities {
        val kept = mutableSetOf(rootId)

        fun <T : SyncedRecord> List<T>.below(parentId: (T) -> String) =
            filter { it.deletedAt == null && (it.id in kept || parentId(it) in kept) }.onEach { kept += it.id }

        // Parents first, so that each level finds those above it.
        val phases = phases.below { it.programId }
        val days = days.below { it.phaseId }
        val sessions = sessions.below { it.dayId }
        val blocks = blocks.below { it.sessionId }
        return PlanEntities(phases, days, sessions, blocks, sets.below { it.blockId })
    }

    operator fun plus(other: PlanEntities) =
        PlanEntities(
            phases + other.phases,
            days + other.days,
            sessions + other.sessions,
            blocks + other.blocks,
            sets + other.sets,
        )

    val ids: Set<String>
        get() = listOf(phases, days, sessions, blocks, sets).flatten().mapTo(mutableSetOf()) { it.id }

    fun only(ids: Set<String>) =
        PlanEntities(
            phases.filter { it.id in ids },
            days.filter { it.id in ids },
            sessions.filter { it.id in ids },
            blocks.filter { it.id in ids },
            sets.filter { it.id in ids },
        )

    fun withMetadata(change: (SyncedMetadata) -> SyncedMetadata) =
        PlanEntities(
            phases.map { it.withMetadata(change(it.metadata())) },
            days.map { it.withMetadata(change(it.metadata())) },
            sessions.map { it.withMetadata(change(it.metadata())) },
            blocks.map { it.withMetadata(change(it.metadata())) },
            sets.map { it.withMetadata(change(it.metadata())) },
        )
}

internal suspend fun PlanDao.livePhases(programId: String) =
    findPhasesIncludingDeleted(programId).filter { it.deletedAt == null }

internal suspend fun PlanDao.liveDays(programId: String) =
    findDaysIncludingDeleted(programId).filter { it.deletedAt == null }

internal suspend fun PlanDao.liveSessions(programId: String) =
    findSessionsIncludingDeleted(programId).filter { it.deletedAt == null }

internal suspend fun PlanDao.liveBlocks(programId: String) =
    findBlocksIncludingDeleted(programId).filter { it.deletedAt == null }

internal suspend fun PlanDao.liveSets(programId: String) =
    findSetsIncludingDeleted(programId).filter { it.deletedAt == null }

/** Every row below a program, also the deleted ones. */
internal suspend fun PlanDao.rows(programId: String) =
    PlanEntities(
        findPhasesIncludingDeleted(programId),
        findDaysIncludingDeleted(programId),
        findSessionsIncludingDeleted(programId),
        findBlocksIncludingDeleted(programId),
        findSetsIncludingDeleted(programId),
    )

internal fun ProgramPhaseEntity.withMetadata(metadata: SyncedMetadata) =
    copy(updatedAt = metadata.updatedAt, deletedAt = metadata.deletedAt, localRevision = metadata.localRevision)

internal fun ProgramDayEntity.withMetadata(metadata: SyncedMetadata) =
    copy(updatedAt = metadata.updatedAt, deletedAt = metadata.deletedAt, localRevision = metadata.localRevision)

internal fun ProgramSessionEntity.withMetadata(metadata: SyncedMetadata) =
    copy(updatedAt = metadata.updatedAt, deletedAt = metadata.deletedAt, localRevision = metadata.localRevision)

internal fun ProgramBlockEntity.withMetadata(metadata: SyncedMetadata) =
    copy(updatedAt = metadata.updatedAt, deletedAt = metadata.deletedAt, localRevision = metadata.localRevision)

internal fun ProgramSetEntity.withMetadata(metadata: SyncedMetadata) =
    copy(updatedAt = metadata.updatedAt, deletedAt = metadata.deletedAt, localRevision = metadata.localRevision)

// Each of these gives the row itself back when the value is the same.
