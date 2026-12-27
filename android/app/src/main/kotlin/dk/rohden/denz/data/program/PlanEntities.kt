package dk.rohden.denz.data.program

import dk.rohden.denz.data.masterdata.metadata
import dk.rohden.denz.data.sync.SyncedMetadata
import dk.rohden.denz.data.sync.SyncedRecord
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.domain.program.PhaseLength
import java.time.Instant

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

/** Every row below a program, also the deleted ones. */
internal suspend fun PlanDao.rows(programId: String) =
    PlanEntities(
        findPhasesIncludingDeleted(programId),
        findDaysIncludingDeleted(programId),
        findSessionsIncludingDeleted(programId),
        findBlocksIncludingDeleted(programId),
        findSetsIncludingDeleted(programId),
    )

private fun ProgramPhaseEntity.withMetadata(metadata: SyncedMetadata) =
    copy(updatedAt = metadata.updatedAt, deletedAt = metadata.deletedAt, localRevision = metadata.localRevision)

private fun ProgramDayEntity.withMetadata(metadata: SyncedMetadata) =
    copy(updatedAt = metadata.updatedAt, deletedAt = metadata.deletedAt, localRevision = metadata.localRevision)

private fun ProgramSessionEntity.withMetadata(metadata: SyncedMetadata) =
    copy(updatedAt = metadata.updatedAt, deletedAt = metadata.deletedAt, localRevision = metadata.localRevision)

private fun ProgramBlockEntity.withMetadata(metadata: SyncedMetadata) =
    copy(updatedAt = metadata.updatedAt, deletedAt = metadata.deletedAt, localRevision = metadata.localRevision)

private fun ProgramSetEntity.withMetadata(metadata: SyncedMetadata) =
    copy(updatedAt = metadata.updatedAt, deletedAt = metadata.deletedAt, localRevision = metadata.localRevision)

// Each of these gives the row itself back when the value is the same.

internal fun ProgramPhaseEntity.withPosition(
    position: Int,
    now: Instant,
) = changeField(metadata(), this.position, position, positionChangedAt, now)?.let {
    withMetadata(it.metadata).copy(position = position, positionChangedAt = it.changedAt)
} ?: this

internal fun ProgramPhaseEntity.withName(
    name: String?,
    now: Instant,
) = changeField(metadata(), this.name, name, nameChangedAt, now)?.let {
    withMetadata(it.metadata).copy(name = name, nameChangedAt = it.changedAt)
} ?: this

internal fun ProgramPhaseEntity.withGapDays(
    gapDays: Int,
    now: Instant,
) = changeField(metadata(), this.gapDays, gapDays, gapDaysChangedAt, now)?.let {
    withMetadata(it.metadata).copy(gapDays = gapDays, gapDaysChangedAt = it.changedAt)
} ?: this

internal fun ProgramPhaseEntity.withLength(
    length: PhaseLength,
    now: Instant,
): ProgramPhaseEntity {
    val kind =
        changeField(metadata(), lengthKind, length.code, lengthKindChangedAt, now)?.let {
            withMetadata(it.metadata).copy(lengthKind = length.code, lengthKindChangedAt = it.changedAt)
        } ?: this
    val count = (length as? PhaseLength.Repeat)?.count
    return changeField(kind.metadata(), kind.repeatCount, count, kind.repeatCountChangedAt, now)?.let {
        kind.withMetadata(it.metadata).copy(repeatCount = count, repeatCountChangedAt = it.changedAt)
    } ?: kind
}
