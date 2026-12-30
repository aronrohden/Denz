package dk.rohden.denz.data.schedule

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import dk.rohden.denz.data.sync.SyncedMetadata
import dk.rohden.denz.data.sync.SyncedRecord
import dk.rohden.denz.domain.schedule.Decision
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.SlotKey
import java.time.Instant
import java.time.LocalDate

@Entity(tableName = "schedule_decision", indices = [Index("program_id"), Index("run_id")])
data class ScheduleDecisionEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    override val id: String,
    @ColumnInfo(name = "created_at")
    override val createdAt: Instant,
    @ColumnInfo(name = "updated_at")
    override val updatedAt: Instant,
    @ColumnInfo(name = "deleted_at")
    override val deletedAt: Instant?,
    @ColumnInfo(name = "local_revision")
    override val localRevision: Long,
    @ColumnInfo(name = "synced_revision", defaultValue = "0")
    override val syncedRevision: Long = 0,
    @ColumnInfo(name = "program_id")
    val programId: String,
    @ColumnInfo(name = "program_id_changed_at")
    val programIdChangedAt: Instant,
    @ColumnInfo(name = "run_id")
    val runId: String,
    @ColumnInfo(name = "run_id_changed_at")
    val runIdChangedAt: Instant,
    @ColumnInfo(name = "kind")
    val kind: String,
    @ColumnInfo(name = "kind_changed_at")
    val kindChangedAt: Instant,
    @ColumnInfo(name = "phase_id")
    val phaseId: String?,
    @ColumnInfo(name = "phase_id_changed_at")
    val phaseIdChangedAt: Instant,
    @ColumnInfo(name = "iteration")
    val iteration: Int?,
    @ColumnInfo(name = "iteration_changed_at")
    val iterationChangedAt: Instant,
    @ColumnInfo(name = "day_id")
    val dayId: String?,
    @ColumnInfo(name = "day_id_changed_at")
    val dayIdChangedAt: Instant,
    @ColumnInfo(name = "session_id")
    val sessionId: String?,
    @ColumnInfo(name = "session_id_changed_at")
    val sessionIdChangedAt: Instant,
    @ColumnInfo(name = "target_day")
    val targetDay: Long?,
    @ColumnInfo(name = "target_day_changed_at")
    val targetDayChangedAt: Instant,
    @ColumnInfo(name = "before_phase_id")
    val beforePhaseId: String?,
    @ColumnInfo(name = "before_phase_id_changed_at")
    val beforePhaseIdChangedAt: Instant,
    @ColumnInfo(name = "before_iteration")
    val beforeIteration: Int?,
    @ColumnInfo(name = "before_iteration_changed_at")
    val beforeIterationChangedAt: Instant,
    @ColumnInfo(name = "before_day_id")
    val beforeDayId: String?,
    @ColumnInfo(name = "before_day_id_changed_at")
    val beforeDayIdChangedAt: Instant,
    @ColumnInfo(name = "decided_day")
    val decidedDay: Long,
    @ColumnInfo(name = "decided_day_changed_at")
    val decidedDayChangedAt: Instant,
) : SyncedRecord

internal fun Decision.toEntity(
    programId: String,
    runId: String,
): ScheduleDecisionEntity {
    require(this !is Decision.Unknown)
    val metadata = SyncedMetadata(id, createdAt, createdAt, deletedAt = null, localRevision = 1, syncedRevision = 0)
    val slot =
        when (this) {
            is Decision.MoveDay -> this.slot
            is Decision.MoveSession -> occurrence.slot
            is Decision.SkipSession -> occurrence.slot
            is Decision.EndPhase -> firstDroppedSlot
            is Decision.SkipPhase, is Decision.RepeatPhase -> null
            is Decision.StartAhead -> targetSlot
            is Decision.Unknown -> error("Unknown decisions are not written by this app")
        }
    val occurrence =
        when (this) {
            is Decision.MoveSession -> this.occurrence
            is Decision.SkipSession -> this.occurrence
            else -> null
        }
    val before = (this as? Decision.StartAhead)?.beforeSlot
    return ScheduleDecisionEntity(
        id = metadata.id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = metadata.deletedAt,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
        programId = programId,
        programIdChangedAt = createdAt,
        runId = runId,
        runIdChangedAt = createdAt,
        kind = kind,
        kindChangedAt = createdAt,
        phaseId = phaseId,
        phaseIdChangedAt = createdAt,
        iteration = slot?.iteration,
        iterationChangedAt = createdAt,
        dayId = slot?.dayId,
        dayIdChangedAt = createdAt,
        sessionId = occurrence?.sessionId,
        sessionIdChangedAt = createdAt,
        targetDay = targetDay?.toEpochDay(),
        targetDayChangedAt = createdAt,
        beforePhaseId = before?.phaseId,
        beforePhaseIdChangedAt = createdAt,
        beforeIteration = before?.iteration,
        beforeIterationChangedAt = createdAt,
        beforeDayId = before?.dayId,
        beforeDayIdChangedAt = createdAt,
        decidedDay = decidedDay.toEpochDay(),
        decidedDayChangedAt = createdAt,
    )
}

internal fun ScheduleDecisionEntity.withMetadata(metadata: SyncedMetadata) =
    copy(updatedAt = metadata.updatedAt, deletedAt = metadata.deletedAt, localRevision = metadata.localRevision)

private val Decision.kind: String
    get() =
        when (this) {
            is Decision.MoveDay -> "move_day"
            is Decision.MoveSession -> "move_session"
            is Decision.SkipSession -> "skip_session"
            is Decision.EndPhase -> "end_phase"
            is Decision.SkipPhase -> "skip_phase"
            is Decision.RepeatPhase -> "repeat_phase"
            is Decision.StartAhead -> "start_ahead"
            is Decision.Unknown -> error("Unknown decisions are not written by this app")
        }

private val Decision.phaseId: String?
    get() =
        when (this) {
            is Decision.MoveDay -> slot.phaseId
            is Decision.MoveSession -> occurrence.slot.phaseId
            is Decision.SkipSession -> occurrence.slot.phaseId
            is Decision.EndPhase -> firstDroppedSlot.phaseId
            is Decision.SkipPhase -> phaseId
            is Decision.RepeatPhase -> phaseId
            is Decision.StartAhead -> targetSlot.phaseId
            is Decision.Unknown -> null
        }

private val Decision.targetDay: LocalDate?
    get() =
        when (this) {
            is Decision.MoveDay -> targetDay
            is Decision.MoveSession -> targetDay
            is Decision.SkipSession -> targetDay
            is Decision.StartAhead -> targetDay
            else -> null
        }
