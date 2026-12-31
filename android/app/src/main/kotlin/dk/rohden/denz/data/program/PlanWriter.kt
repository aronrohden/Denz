package dk.rohden.denz.data.program

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.metadata
import dk.rohden.denz.data.masterdata.unlessWriteFails
import dk.rohden.denz.data.schedule.ProgramRunEntity
import dk.rohden.denz.data.schedule.withMetadata
import dk.rohden.denz.data.sync.SyncedRecord
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.data.sync.deleteRecord
import dk.rohden.denz.data.sync.newSyncedMetadata
import dk.rohden.denz.data.sync.restoreRecord
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.GAP_DAYS
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.MAX_BLOCKS_PER_SESSION
import dk.rohden.denz.domain.program.MAX_DAYS_PER_PHASE
import dk.rohden.denz.domain.program.MAX_PHASES
import dk.rohden.denz.domain.program.MAX_SESSIONS_PER_DAY
import dk.rohden.denz.domain.program.MAX_SETS_PER_BLOCK
import dk.rohden.denz.domain.program.PROGRAM_NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanCopier
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.PlanRows
import dk.rohden.denz.domain.program.PlanSet
import dk.rohden.denz.domain.program.PlanTreeBuilder
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.program.TIME_OF_DAY_MINUTES
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.domain.program.canAddBlock
import dk.rohden.denz.domain.program.canAddPhase
import dk.rohden.denz.domain.program.canAddSession
import dk.rohden.denz.domain.program.day
import dk.rohden.denz.domain.program.ids
import dk.rohden.denz.domain.program.session
import dk.rohden.denz.domain.program.validateNotes
import dk.rohden.denz.domain.program.validatePlanName
import dk.rohden.denz.domain.program.validateProgramName
import dk.rohden.denz.portable.data.ImportTarget
import dk.rohden.denz.portable.data.TargetKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import dk.rohden.denz.data.schedule.withMetadata as withScheduleDecisionMetadata

private const val MAX_EPOCH_DAY = 2_932_896L

/**
 * Writes are queued before the call returns and are finished also when nobody waits for them, one at a time in the
 * order of the calls.
 */
interface PlanEditing {
    /** A plan read at this revision or a later one includes every write that is done now. */
    val revision: Long

    /**
     * Adds a draft program with one phase, one day and one empty session. Gives its id, or null when the name is
     * invalid or storage rejects the write.
     */
    fun createBlank(name: String): Deferred<String?>

    /** False when the edit was not stored. A catalogue program is never edited. */
    fun write(
        programId: String,
        edit: PlanEdit,
    ): Deferred<Boolean>

    /** Moves the program on in its lifecycle. False when nothing was stored, as when the change does not fit it. */
    fun change(
        programId: String,
        change: LifecycleChange,
        startDay: LocalDate? = null,
    ): Deferred<Boolean>

    /**
     * Adds a draft with everything the program has, under new ids and independent of it, which with [start] is started
     * in the same write. Gives its id, or null when nothing was stored.
     */
    fun copy(
        programId: String,
        start: Boolean = false,
        startDay: LocalDate? = null,
    ): Deferred<String?>

    /** Gives each pre-existing active program without a live run a deterministic local start date. */
    fun backfillRuns(): Deferred<Unit>

    /** Deletes the program with everything in it. Null when nothing was deleted. */
    fun delete(programId: String): Deferred<DeletedProgram?>

    /** Undoes [delete]. False when nothing was brought back. */
    fun restore(deleted: DeletedProgram): Deferred<Boolean>
}

enum class LifecycleChange(
    internal val from: Lifecycle.Known,
    internal val to: Lifecycle.Known,
) {
    START(Lifecycle.Known.DRAFT, Lifecycle.Known.ACTIVE),
    RESTART(Lifecycle.Known.COMPLETED, Lifecycle.Known.ACTIVE),

    /** The program has run to its end. */
    COMPLETE(Lifecycle.Known.ACTIVE, Lifecycle.Known.COMPLETED),
}

fun PlanEditing.start(
    programId: String,
    startDay: LocalDate,
) = change(programId, LifecycleChange.START, startDay)

/** Convenience for callers that intentionally start today without presenting a date choice. */
fun PlanEditing.start(programId: String) = change(programId, LifecycleChange.START)

fun PlanEditing.restart(
    programId: String,
    startDay: LocalDate,
) = change(programId, LifecycleChange.RESTART, startDay)

/** Convenience for callers that intentionally restart today without presenting a date choice. */
fun PlanEditing.restart(programId: String) = change(programId, LifecycleChange.RESTART)

fun PlanEditing.complete(programId: String) = change(programId, LifecycleChange.COMPLETE)

/** A program that was deleted, with the ids of the rows below it that went with it. */
data class DeletedProgram(
    val id: String,
    val name: String,
    val rowIds: Set<String>,
    val runIds: Set<String> = emptySet(),
    val scheduleDecisionIds: Set<String> = emptySet(),
)

private fun validName(name: String?): String? =
    name?.let { requireNotNull(validatePlanName(it) as? NameResult.Valid).name.ifEmpty { null } }

private fun List<String>.placed(
    id: String,
    index: Int,
): List<String> = (this - id).toMutableList().apply { add(index.coerceIn(0, size), id) }

/** The rows of [rows] that have to change for them to be in the order that [order] gives their ids. */
private fun <T : SyncedRecord> moved(
    rows: List<T>,
    position: (T) -> Int,
    order: (List<String>) -> List<String>,
    place: (T, Int) -> T,
): List<T> {
    val sorted = rows.sortedWith(compareBy<T> { position(it) }.thenBy { it.id })
    val places = order(sorted.map { it.id }).withIndex().associate { it.value to it.index }
    return sorted.mapNotNull { row -> place(row, places.getValue(row.id)).takeIf { it != row } }
}

/** What the writes of phases, days and sessions have in common. */
private class PlanRowWrites(
    val dao: PlanDao,
    private val clock: Clock,
) {
    fun now(): Instant = clock.instant()

    fun today(): LocalDate = LocalDate.now(clock)

    fun localDate(instant: Instant): LocalDate = instant.atZone(clock.zone).toLocalDate()

    suspend fun insert(rows: PlanEntities) {
        dao.insertPhases(rows.phases)
        dao.insertDays(rows.days)
        dao.insertSessions(rows.sessions)
        dao.insertBlocks(rows.blocks)
        dao.insertSets(rows.sets)
    }

    suspend fun update(rows: PlanEntities) = dao.update(rows.phases, rows.days, rows.sessions, rows.blocks, rows.sets)

    suspend fun delete(rows: PlanEntities) {
        val now = now()
        update(rows.withMetadata { deleteRecord(it, now) })
    }

    // Only what was there when it was deleted, so that what was deleted before stays deleted.
    suspend fun restore(
        programId: String,
        ids: Set<String>,
    ) {
        val now = now()
        update(dao.rows(programId).only(ids).withMetadata { restoreRecord(it, now) })
    }

    suspend fun orderPhases(
        programId: String,
        order: (List<String>) -> List<String>,
    ) {
        val now = now()
        val rows = moved(dao.livePhases(programId), { it.position }, order) { row, at -> row.withPosition(at, now) }
        update(PlanEntities(phases = rows))
    }

    suspend fun orderDays(
        programId: String,
        phaseId: String,
        order: (List<String>) -> List<String>,
    ) {
        val now = now()
        val days = dao.liveDays(programId).filter { it.phaseId == phaseId }
        update(PlanEntities(days = moved(days, { it.position }, order) { row, at -> row.withPosition(at, now) }))
    }

    suspend fun orderBlocks(
        programId: String,
        sessionId: String,
        order: (List<String>) -> List<String>,
    ) {
        val now = now()
        val blocks = dao.liveBlocks(programId).filter { it.sessionId == sessionId }
        update(PlanEntities(blocks = moved(blocks, { it.position }, order) { row, at -> row.withPosition(at, now) }))
    }

    suspend fun orderSessions(
        programId: String,
        dayId: String,
        order: (List<String>) -> List<String>,
    ) {
        val now = now()
        val sessions = dao.liveSessions(programId).filter { it.dayId == dayId }
        val rows = moved(sessions, { it.position }, order) { row, at -> row.withPosition(at, now) }
        update(PlanEntities(sessions = rows))
    }
}

private class PhaseWrites(
    private val rows: PlanRowWrites,
) {
    suspend fun apply(
        programId: String,
        edit: PlanEdit.PhaseEdit,
    ) {
        when (edit) {
            is PlanEdit.InsertPhase -> {
                insert(programId, edit.phase, edit.index)
            }

            is PlanEdit.DeletePhase -> {
                delete(programId, edit.phaseId)
            }

            is PlanEdit.RestorePhase -> {
                restore(programId, edit.phase, edit.index)
            }

            is PlanEdit.SetPhaseName -> {
                change(programId, edit.phaseId) { withName(validName(edit.name), it) }
            }

            is PlanEdit.SetPhaseLength -> {
                change(programId, edit.phaseId) { withLength(edit.length, it) }
            }

            is PlanEdit.SetPhaseGap -> {
                require(edit.gapDays in GAP_DAYS)
                change(programId, edit.phaseId) { withGapDays(edit.gapDays, it) }
            }
        }
    }

    private suspend fun insert(
        programId: String,
        phase: Phase,
        index: Int,
    ) {
        check(rows.dao.livePhases(programId).size < MAX_PHASES)
        rows.insert(newPhaseRows(programId, phase, index, rows.now()))
        rows.orderPhases(programId) { it.placed(phase.id, index) }
    }

    private suspend fun delete(
        programId: String,
        phaseId: String,
    ) {
        check(rows.dao.livePhases(programId).any { it.id != phaseId })
        rows.delete(rows.dao.rows(programId).liveSubtree(phaseId))
    }

    private suspend fun restore(
        programId: String,
        phase: Phase,
        index: Int,
    ) {
        rows.restore(programId, phase.ids())
        rows.orderPhases(programId) { it.placed(phase.id, index) }
    }

    private suspend fun change(
        programId: String,
        phaseId: String,
        change: ProgramPhaseEntity.(Instant) -> ProgramPhaseEntity,
    ) {
        val phase = rows.dao.livePhases(programId).single { it.id == phaseId }
        rows.update(PlanEntities(phases = listOf(phase.change(rows.now()))))
    }
}

private class DayWrites(
    private val rows: PlanRowWrites,
) {
    suspend fun apply(
        programId: String,
        edit: PlanEdit.DayEdit,
    ) {
        when (edit) {
            is PlanEdit.InsertDay -> insert(programId, edit.phaseId, edit.day, edit.index)
            is PlanEdit.DeleteDay -> delete(programId, edit.dayId)
            is PlanEdit.RestoreDay -> restore(programId, edit.phaseId, edit.day, edit.index)
            is PlanEdit.MakeRest -> makeRest(programId, edit.dayId)
            is PlanEdit.EndRest -> endRest(programId, edit.dayId, edit.sessions)
            is PlanEdit.MakeTraining -> makeTraining(programId, edit.dayId, edit.session)
        }
    }

    private suspend fun insert(
        programId: String,
        phaseId: String,
        day: Day,
        index: Int,
    ) {
        check(rows.dao.livePhases(programId).any { it.id == phaseId })
        check(rows.dao.liveDays(programId).count { it.phaseId == phaseId } < MAX_DAYS_PER_PHASE)
        rows.insert(newDayRows(programId, phaseId, day, index, rows.now()))
        rows.orderDays(programId, phaseId) { it.placed(day.id, index) }
    }

    private suspend fun delete(
        programId: String,
        dayId: String,
    ) {
        val days = rows.dao.liveDays(programId)
        val phaseId = days.single { it.id == dayId }.phaseId
        check(days.any { it.phaseId == phaseId && it.id != dayId })
        rows.delete(rows.dao.rows(programId).liveSubtree(dayId))
    }

    private suspend fun restore(
        programId: String,
        phaseId: String,
        day: Day,
        index: Int,
    ) {
        rows.restore(programId, day.ids())
        rows.orderDays(programId, phaseId) { it.placed(day.id, index) }
    }

    private suspend fun makeRest(
        programId: String,
        dayId: String,
    ) {
        rows.delete(
            rows.dao
                .rows(programId)
                .liveSubtree(dayId)
                .copy(days = emptyList()),
        )
        setRest(programId, dayId, rest = true)
    }

    private suspend fun endRest(
        programId: String,
        dayId: String,
        sessions: List<Session>,
    ) {
        rows.restore(programId, sessions.flatMapTo(mutableSetOf()) { it.ids() })
        setRest(programId, dayId, rest = false)
    }

    private suspend fun makeTraining(
        programId: String,
        dayId: String,
        session: Session,
    ) {
        setRest(programId, dayId, rest = false)
        if (rows.dao.liveSessions(programId).none { it.dayId == dayId }) {
            rows.insert(newSessionRows(programId, dayId, session, position = 0, rows.now()))
        }
    }

    private suspend fun setRest(
        programId: String,
        dayId: String,
        rest: Boolean,
    ) {
        val day = rows.dao.liveDays(programId).single { it.id == dayId }
        rows.update(PlanEntities(days = listOf(day.withRest(rest, rows.now()))))
    }
}

private class SessionWrites(
    private val rows: PlanRowWrites,
) {
    suspend fun apply(
        programId: String,
        edit: PlanEdit.SessionEdit,
    ) {
        when (edit) {
            is PlanEdit.InsertSession -> {
                insert(programId, edit.dayId, edit.session, edit.index)
            }

            is PlanEdit.DeleteSession -> {
                delete(programId, edit.sessionId)
            }

            is PlanEdit.RestoreSession -> {
                restore(programId, edit.dayId, edit.session, edit.index)
            }

            is PlanEdit.SetSessionName -> {
                change(programId, edit.sessionId) { withName(validName(edit.name), it) }
            }

            is PlanEdit.SetSessionTime -> {
                require(edit.minutes == null || edit.minutes in TIME_OF_DAY_MINUTES)
                change(programId, edit.sessionId) { withTimeOfDay(edit.minutes, it) }
            }
        }
    }

    private suspend fun insert(
        programId: String,
        dayId: String,
        session: Session,
        index: Int,
    ) {
        check(rows.dao.liveDays(programId).any { it.id == dayId && !it.rest })
        check(rows.dao.liveSessions(programId).count { it.dayId == dayId } < MAX_SESSIONS_PER_DAY)
        rows.insert(newSessionRows(programId, dayId, session, index, rows.now()))
        rows.orderSessions(programId, dayId) { it.placed(session.id, index) }
    }

    private suspend fun delete(
        programId: String,
        sessionId: String,
    ) {
        val sessions = rows.dao.liveSessions(programId)
        val dayId = sessions.single { it.id == sessionId }.dayId
        check(sessions.any { it.dayId == dayId && it.id != sessionId })
        rows.delete(rows.dao.rows(programId).liveSubtree(sessionId))
    }

    private suspend fun restore(
        programId: String,
        dayId: String,
        session: Session,
        index: Int,
    ) {
        rows.restore(programId, session.ids())
        rows.orderSessions(programId, dayId) { it.placed(session.id, index) }
    }

    private suspend fun change(
        programId: String,
        sessionId: String,
        change: ProgramSessionEntity.(Instant) -> ProgramSessionEntity,
    ) {
        val session = rows.dao.liveSessions(programId).single { it.id == sessionId }
        rows.update(PlanEntities(sessions = listOf(session.change(rows.now()))))
    }
}

private class BlockWrites(
    private val rows: PlanRowWrites,
) {
    suspend fun apply(
        programId: String,
        edit: PlanEdit.BlockEdit,
    ) {
        when (edit) {
            is PlanEdit.InsertBlock -> insert(programId, edit.sessionId, edit.block, edit.index)
            is PlanEdit.DeleteBlock -> delete(programId, edit.blockId)
            is PlanEdit.RestoreBlock -> restore(programId, edit.sessionId, edit.block, edit.index)
            is PlanEdit.SwapExercise -> swap(programId, edit)
            is PlanEdit.SetTargets -> setTargets(programId, edit)
            is PlanEdit.ResizeSets -> resize(programId, edit.blockId, edit.kind, edit.sets)
            is PlanEdit.SetCustomised -> change(programId, edit.blockId) { withCustomised(edit.customised, it) }
            is PlanEdit.SetNotes -> setNotes(programId, edit)
        }
    }

    private suspend fun setNotes(
        programId: String,
        edit: PlanEdit.SetNotes,
    ) {
        require(edit.notes == null || validateNotes(edit.notes) is NameResult.Valid)
        change(programId, edit.blockId) { withNotes(edit.notes, it) }
    }

    private suspend fun change(
        programId: String,
        blockId: String,
        change: ProgramBlockEntity.(Instant) -> ProgramBlockEntity,
    ) {
        val block = rows.dao.liveBlocks(programId).single { it.id == blockId }
        rows.update(PlanEntities(blocks = listOf(block.change(rows.now()))))
    }

    private suspend fun insert(
        programId: String,
        sessionId: String,
        block: Block,
        index: Int,
    ) {
        check(rows.dao.liveSessions(programId).any { it.id == sessionId })
        check(rows.dao.liveBlocks(programId).count { it.sessionId == sessionId } < MAX_BLOCKS_PER_SESSION)
        val now = rows.now()
        rows.insert(
            PlanEntities(
                blocks = listOf(newBlock(block, programId, sessionId, index, now)),
                sets = block.sets.mapIndexed { at, set -> newSet(set, programId, block.id, at, now) },
            ),
        )
        rows.orderBlocks(programId, sessionId) { it.placed(block.id, index) }
    }

    private suspend fun delete(
        programId: String,
        blockId: String,
    ) {
        check(rows.dao.liveBlocks(programId).any { it.id == blockId })
        rows.delete(rows.dao.rows(programId).liveSubtree(blockId))
    }

    private suspend fun restore(
        programId: String,
        sessionId: String,
        block: Block,
        index: Int,
    ) {
        rows.restore(programId, block.ids())
        rows.orderBlocks(programId, sessionId) { it.placed(block.id, index) }
    }

    private suspend fun swap(
        programId: String,
        edit: PlanEdit.SwapExercise,
    ) {
        val block = rows.dao.liveBlocks(programId).single { it.id == edit.blockId }
        val now = rows.now()
        val targets = edit.sets.associateBy { it.id }
        val sets =
            blockSets(programId, edit.blockId).filter { it.deletedAt == null }.mapNotNull { row ->
                targets[row.id]?.let {
                    row
                        .withReps(it.reps, now)
                        .withWeight(it.weightKg, now)
                        .withDuration(it.durationSeconds, now)
                        .withDistance(it.distanceM, now)
                }
            }
        rows.update(PlanEntities(blocks = listOf(block.withExercise(edit.exerciseId, edit.optionId, now)), sets = sets))
    }

    private suspend fun setTargets(
        programId: String,
        edit: PlanEdit.SetTargets,
    ) {
        require(edit.values.values.all(edit.field::accepts))
        val now = rows.now()
        val sets =
            blockSets(programId, edit.blockId)
                .filter { it.deletedAt == null && it.id in edit.values }
                .map { row ->
                    val value = edit.values[row.id]
                    when (edit.field) {
                        TargetField.REPS -> row.withReps(value?.toInt(), now)
                        TargetField.WEIGHT -> row.withWeight(value, now)
                        TargetField.DISTANCE -> row.withDistance(value, now)
                        TargetField.DURATION -> row.withDuration(value, now)
                        TargetField.COOLDOWN -> row.withCooldown(value, now)
                    }
                }
        rows.update(PlanEntities(sets = sets))
    }

    /** The sets of one block of the program, also the deleted ones, without reading those of other blocks. */
    private suspend fun blockSets(
        programId: String,
        blockId: String,
    ) = rows.dao.findBlockSetsIncludingDeleted(blockId).filter { it.programId == programId }

    // Sets that come back, as when a smaller number was typed on the way to a larger one, are restored.
    private suspend fun resize(
        programId: String,
        blockId: String,
        kind: SetKind,
        sets: List<PlanSet>,
    ) {
        check(rows.dao.liveBlocks(programId).any { it.id == blockId })
        val stored = blockSets(programId, blockId)
        val live = stored.filter { it.deletedAt == null }
        val kept = sets.mapTo(mutableSetOf()) { it.id }
        val others = live.count { it.kind != kind.code }
        check(kind != SetKind.Known.WORKING || kept.isNotEmpty())
        check(kept.size + others <= MAX_SETS_PER_BLOCK)
        rows.delete(PlanEntities(sets = live.filter { it.kind == kind.code && it.id !in kept }))
        val now = rows.now()
        val restored = stored.filter { it.deletedAt != null && it.id in kept }
        rows.update(PlanEntities(sets = restored).withMetadata { restoreRecord(it, now) })
        val known = stored.mapTo(mutableSetOf()) { it.id }
        // Also after the restored sets, which keep the places they had.
        val places = stored.filter { it.deletedAt == null || it.id in kept }
        val after = (places.maxOfOrNull { it.position } ?: -1) + 1
        val added =
            sets.filterNot { it.id in known }.mapIndexed { at, set ->
                newSet(set, programId, blockId, after + at, now)
            }
        rows.insert(PlanEntities(sets = added))
    }
}

/** The writes of a program as a whole. */
private class ProgramWrites(
    private val database: DenzDatabase,
    private val rows: PlanRowWrites,
    private val ids: IdGenerator,
) {
    suspend fun createBlank(name: String): String? {
        val valid = validateProgramName(name) as? NameResult.Valid ?: return null
        val now = rows.now()
        val program = newProgram(ids.newId(), valid.name, now)
        val phase = newPhase(ids.newId(), program.id, position = 0, now)
        val day = newDay(ids.newId(), program.id, phase.id, position = 0, now)
        val session = newSession(ids.newId(), program.id, day.id, position = 0, now)
        database.programDao().insert(program)
        rows.insert(PlanEntities(listOf(phase), listOf(day), listOf(session)))
        return program.id
    }

    /** Adds [program] with everything in it as a draft, under the ids it has. For a caller that is in a transaction. */
    suspend fun add(program: Program) {
        val now = rows.now()
        database.programDao().insert(newProgram(program.id, program.name, now).copy(creditName = program.creditName))
        program.phases.forEachIndexed { index, phase ->
            rows.insert(newPhaseRows(program.id, phase, index, now))
        }
    }

    suspend fun rename(
        program: ProgramEntity,
        name: String,
    ) {
        val valid = requireNotNull(validateProgramName(name) as? NameResult.Valid)
        changeField(program.metadata(), program.name, valid.name, program.nameChangedAt, rows.now())?.let {
            database.programDao().update(
                program.withMetadata(it.metadata).copy(name = valid.name, nameChangedAt = it.changedAt),
            )
        }
    }

    /** Also true for a program that is there already, as when an action is tapped twice. */
    suspend fun move(
        program: ProgramEntity,
        change: LifecycleChange,
        startDay: LocalDate?,
    ): Boolean {
        val to = change.to
        if (program.lifecycle != change.from.code) return program.lifecycle == to.code
        val now = rows.now()
        writeLifecycle(program, to, now)
        if (change == LifecycleChange.START || change == LifecycleChange.RESTART) {
            insertRun(program.id, startDay ?: rows.today(), now)
        }
        return true
    }

    suspend fun writeLifecycle(
        program: ProgramEntity,
        lifecycle: Lifecycle.Known,
        now: Instant = rows.now(),
    ) {
        val changed =
            changeField(
                program.metadata(),
                program.lifecycle,
                lifecycle.code,
                program.lifecycleChangedAt,
                now,
            ) ?: return
        database.programDao().update(
            program
                .withMetadata(changed.metadata)
                .copy(lifecycle = lifecycle.code, lifecycleChangedAt = changed.changedAt),
        )
    }

    suspend fun copy(
        program: ProgramEntity,
        start: Boolean,
        startDay: LocalDate?,
    ): String {
        val tree = checkNotNull(PlanTreeBuilder.build(rows.dao.liveRows(program)))
        val name =
            if (program.defaultKey == null) {
                checkNotNull(PlanCopier.copyName(program.name, PROGRAM_NAME_MAX_CODE_POINTS))
            } else {
                val taken = database.programDao().findOwnLiveNames()
                PlanCopier.numberedName(program.name, PROGRAM_NAME_MAX_CODE_POINTS, taken)
            }
        val now = rows.now()
        val lifecycle = if (start) Lifecycle.Known.ACTIVE else Lifecycle.Known.DRAFT
        val copy =
            newProgram(ids.newId(), name, now).copy(
                creditName = program.creditName,
                lifecycle = lifecycle.code,
                lifecycleChangedAt = now,
            )
        database.programDao().insert(copy)
        tree.phases.forEachIndexed { index, phase ->
            rows.insert(newPhaseRows(copy.id, PlanCopier.copy(phase, ids::newId), index, now))
        }
        if (start) insertRun(copy.id, startDay ?: rows.today(), now)
        return copy.id
    }

    suspend fun backfillRuns() {
        val programs = database.programDao().findLiveActive()
        if (programs.isEmpty()) return
        val existing =
            database
                .programRunDao()
                .findLiveForPrograms(programs.map { it.id })
                .mapTo(mutableSetOf()) { it.programId }
        val now = rows.now()
        programs.filterNot { it.id in existing }.forEach { program ->
            insertRun(program.id, rows.localDate(program.lifecycleChangedAt), now, allowPast = true)
        }
    }

    private suspend fun insertRun(
        programId: String,
        startDay: LocalDate,
        now: Instant,
        allowPast: Boolean = false,
    ) {
        if (!allowPast) require(!startDay.isBefore(rows.today()))
        require(startDay.toEpochDay() in 0L..MAX_EPOCH_DAY)
        val metadata = newSyncedMetadata(ids.newId(), now)
        database.programRunDao().insert(
            ProgramRunEntity(
                id = metadata.id,
                createdAt = metadata.createdAt,
                updatedAt = metadata.updatedAt,
                deletedAt = metadata.deletedAt,
                localRevision = metadata.localRevision,
                syncedRevision = metadata.syncedRevision,
                programId = programId,
                programIdChangedAt = now,
                startDay = startDay.toEpochDay(),
                startDayChangedAt = now,
            ),
        )
    }

    suspend fun delete(program: ProgramEntity): DeletedProgram {
        val below = rows.dao.rows(program.id).liveSubtree(program.id)
        rows.delete(below)
        val now = rows.now()
        database.programDao().update(program.withMetadata(deleteRecord(program.metadata(), now)))
        val runs = database.programRunDao().findLiveForProgram(program.id)
        runs.forEach { run ->
            database.programRunDao().update(run.withMetadata(deleteRecord(run.metadata(), now)))
        }
        val decisions = database.scheduleDecisionDao().findLiveForProgram(program.id)
        decisions.forEach { decision ->
            database.scheduleDecisionDao().update(
                decision.withScheduleDecisionMetadata(deleteRecord(decision.metadata(), now)),
            )
        }
        return DeletedProgram(
            program.id,
            program.name,
            below.ids,
            runs.mapTo(mutableSetOf()) { it.id },
            decisions.mapTo(mutableSetOf()) { it.id },
        )
    }

    suspend fun restore(deleted: DeletedProgram): Boolean {
        val program = database.programDao().findByIdIncludingDeleted(deleted.id) ?: return false
        database.programDao().update(program.withMetadata(restoreRecord(program.metadata(), rows.now())))
        rows.restore(deleted.id, deleted.rowIds)
        deleted.runIds.forEach { id ->
            database.programRunDao().findByIdIncludingDeleted(id)?.let { run ->
                database.programRunDao().update(run.withMetadata(restoreRecord(run.metadata(), rows.now())))
            }
        }
        deleted.scheduleDecisionIds.forEach { id ->
            database.scheduleDecisionDao().findByIdIncludingDeleted(id)?.let { decision ->
                database.scheduleDecisionDao().update(
                    decision.withScheduleDecisionMetadata(restoreRecord(decision.metadata(), rows.now())),
                )
            }
        }
        return true
    }
}

private suspend fun PlanRowWrites.reorder(
    programId: String,
    edit: PlanEdit.Reorder,
) {
    val order = { ids: List<String> -> edit.orderedIds.filter(ids::contains) + (ids - edit.orderedIds.toSet()) }
    when {
        edit.parentId == programId -> {
            orderPhases(programId, order)
        }

        dao.liveDays(programId).any { it.phaseId == edit.parentId } -> {
            orderDays(programId, edit.parentId, order)
        }

        dao.liveSessions(programId).any { it.dayId == edit.parentId } -> {
            orderSessions(programId, edit.parentId, order)
        }

        else -> {
            orderBlocks(programId, edit.parentId, order)
        }
    }
}

/** The plan writes of an import and of its undo. For a caller that is in a transaction. */
class PlanImports
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val clock: Clock,
        ids: IdGenerator,
    ) {
        private val rows by lazy { PlanRowWrites(database.planDao(), clock) }
        private val phases by lazy { PhaseWrites(rows) }
        private val sessions by lazy { SessionWrites(rows) }
        private val blocks by lazy { BlockWrites(rows) }
        private val programs by lazy { ProgramWrites(database, rows, ids) }

        /** The program of [target] while it can take what the target accepts, or else null. */
        suspend fun place(target: ImportTarget): Program? {
            val program = programOf(target.kind, target.id)?.let { tree(it) } ?: return null
            val fits =
                when (target.kind) {
                    TargetKind.PROGRAM -> canAddPhase(program)
                    TargetKind.DAY -> program.day(target.id)?.let { !it.rest && canAddSession(it) } == true
                    TargetKind.SESSION -> program.session(target.id)?.let(::canAddBlock) == true
                }
            return program.takeIf { fits && it.defaultKey == null }
        }

        /**
         * Adds the rows of the default programs of the bundled [file] that no row has the id of, deleted rows
         * included.
         */
        suspend fun addMissingDefaults(
            file: PortableFileV3,
            now: Instant,
        ) = defaultPrograms(file, now).forEach {
            if (database.programDao().findByIdIncludingDeleted(it.program.id) == null) {
                database.programDao().insert(it.program)
            }
            val stored = rows.dao.rows(it.program.id).ids
            rows.insert(it.below.only(it.below.ids - stored))
        }

        suspend fun addProgram(program: Program) = programs.add(program)

        suspend fun addPhase(
            programId: String,
            phase: Phase,
        ) {
            val last = checkNotNull(tree(programId)).phases.last()
            if (last.length == PhaseLength.Forever) {
                phases.apply(programId, PlanEdit.SetPhaseLength(last.id, PhaseLength.Once))
            }
            phases.apply(programId, PlanEdit.InsertPhase(phase, Int.MAX_VALUE))
        }

        suspend fun addSession(
            dayId: String,
            session: Session,
        ) {
            val programId = checkNotNull(programOf(TargetKind.DAY, dayId))
            sessions.apply(programId, PlanEdit.InsertSession(dayId, session, Int.MAX_VALUE))
        }

        suspend fun addBlock(
            sessionId: String,
            block: Block,
        ) {
            val programId = checkNotNull(programOf(TargetKind.SESSION, sessionId))
            blocks.apply(programId, PlanEdit.InsertBlock(sessionId, block, Int.MAX_VALUE))
        }

        suspend fun isLive(id: String): Boolean =
            database.programDao().findByIdIncludingDeleted(id)?.let { it.deletedAt == null } == true

        /**
         * Deletes the programs, phases, sessions or blocks [ids] with everything in them. An id after [FOREVER] is a
         * phase that repeats forever again when it is the last one once more.
         */
        suspend fun remove(ids: List<String>) {
            val (followed, added) = ids.partition { it.startsWith(FOREVER) }
            added.forEach { id ->
                val program = database.programDao().findByIdIncludingDeleted(id)
                if (program != null) {
                    if (program.deletedAt == null) programs.delete(program)
                } else {
                    database
                        .planDao()
                        .findProgramIdIncludingDeleted(
                            id,
                        )?.let { rows.delete(rows.dao.rows(it).liveSubtree(id)) }
                }
            }
            followed.forEach { restoreForever(it.removePrefix(FOREVER)) }
        }

        private suspend fun restoreForever(phaseId: String) {
            val programId = database.planDao().findProgramIdIncludingDeleted(phaseId) ?: return
            val last = tree(programId)?.phases?.lastOrNull()
            if (last?.id == phaseId && last.length == PhaseLength.Once && last.gapDays == 0) {
                phases.apply(programId, PlanEdit.SetPhaseLength(phaseId, PhaseLength.Forever))
            }
        }

        private suspend fun programOf(
            kind: TargetKind,
            id: String,
        ): String? = if (kind == TargetKind.PROGRAM) id else database.planDao().findProgramIdIncludingDeleted(id)

        private suspend fun tree(programId: String): Program? {
            val program =
                database.programDao().findByIdIncludingDeleted(programId)?.takeIf { it.deletedAt == null }
                    ?: return null
            return PlanTreeBuilder.build(rows.dao.liveRows(program))
        }

        companion object {
            const val FOREVER = "forever:"
        }
    }

internal suspend fun PlanDao.liveRows(program: ProgramEntity) =
    PlanRows(
        program = program.toRow(),
        phases = livePhases(program.id).map { it.toRow() },
        days = liveDays(program.id).map { it.toRow() },
        sessions = liveSessions(program.id).map { it.toRow() },
        blocks = liveBlocks(program.id).map { it.toRow() },
        sets = liveSets(program.id).map { it.toRow() },
    )

private suspend fun DenzDatabase.liveProgram(programId: String): ProgramEntity? =
    programDao().findByIdIncludingDeleted(programId)?.takeIf { it.deletedAt == null }

/** The only writer of the program tables. */
class PlanWriter
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val queue: LocalUserWriteQueue,
        private val clock: Clock,
        private val ids: IdGenerator,
    ) : PlanEditing {
        private val rows by lazy { PlanRowWrites(database.planDao(), clock) }
        private val phases by lazy { PhaseWrites(rows) }
        private val days by lazy { DayWrites(rows) }
        private val sessions by lazy { SessionWrites(rows) }
        private val blocks by lazy { BlockWrites(rows) }
        private val programs by lazy { ProgramWrites(database, rows, ids) }
        internal val scheduleLifecycle: ScheduleLifecycleActions by lazy {
            PlanScheduleLifecycleActions(database, programs)
        }

        override val revision: Long
            get() = database.planRevision.get()

        override fun createBlank(name: String): Deferred<String?> =
            enqueue<String?>(failed = null) { programs.createBlank(name) }

        /** Adds [program] with everything in it as a draft in one write. False when storage rejects it. */
        fun add(program: Program): Deferred<Boolean> =
            enqueue(failed = false) {
                programs.add(program)
                true
            }

        override fun write(
            programId: String,
            edit: PlanEdit,
        ): Deferred<Boolean> =
            onOwnProgram(programId, failed = false) {
                apply(it, edit)
                true
            }

        override fun change(
            programId: String,
            change: LifecycleChange,
            startDay: LocalDate?,
        ): Deferred<Boolean> = onOwnProgram(programId, failed = false) { programs.move(it, change, startDay) }

        // A catalogue program can be copied, since copying does not write to it.
        override fun copy(
            programId: String,
            start: Boolean,
            startDay: LocalDate?,
        ): Deferred<String?> =
            enqueue<String?>(
                failed = null,
            ) { database.liveProgram(programId)?.let { programs.copy(it, start, startDay) } }

        override fun backfillRuns(): Deferred<Unit> = enqueue(failed = Unit) { programs.backfillRuns() }

        override fun delete(programId: String): Deferred<DeletedProgram?> =
            onOwnProgram<DeletedProgram?>(programId, failed = null) { programs.delete(it) }

        override fun restore(deleted: DeletedProgram): Deferred<Boolean> =
            enqueue(failed = false) { programs.restore(deleted) }

        /** A write to a program of the user's own, which a catalogue program is not. */
        private fun <T> onOwnProgram(
            programId: String,
            failed: T,
            write: suspend (ProgramEntity) -> T,
        ): Deferred<T> =
            enqueue(failed) {
                val program = database.liveProgram(programId)
                if (program == null || program.defaultKey != null) failed else write(program)
            }

        // An edit that cannot be stored throws, which leaves nothing of its transaction behind.
        private suspend fun apply(
            program: ProgramEntity,
            edit: PlanEdit,
        ) {
            when (edit) {
                is PlanEdit.Batch -> edit.edits.forEach { apply(program, it) }
                is PlanEdit.SetProgramName -> programs.rename(program, edit.name)
                is PlanEdit.PhaseEdit -> phases.apply(program.id, edit)
                is PlanEdit.DayEdit -> days.apply(program.id, edit)
                is PlanEdit.SessionEdit -> sessions.apply(program.id, edit)
                is PlanEdit.BlockEdit -> blocks.apply(program.id, edit)
                is PlanEdit.Reorder -> rows.reorder(program.id, edit)
            }
        }

        private fun <T> enqueue(
            failed: T,
            write: suspend () -> T,
        ): Deferred<T> {
            val result = CompletableDeferred<T>()
            queue.enqueue {
                // Not with ?: inside the block, where null is a result of its own.
                val written =
                    unlessWriteFails {
                        Result.success(
                            database.withTransaction { write().also { database.planRevision.incrementAndGet() } },
                        )
                    }
                result.complete(if (written == null) failed else written.getOrThrow())
            }
            return result
        }
    }

internal interface ScheduleLifecycleActions {
    suspend fun completeFromSchedule(programId: String)

    suspend fun restoreActiveFromSchedule(programId: String)

    suspend fun isActiveOwnProgram(programId: String): Boolean
}

/** Schedule-only lifecycle writes run inside ScheduleWriter's existing queued transaction. */
private class PlanScheduleLifecycleActions(
    private val database: DenzDatabase,
    private val programs: ProgramWrites,
) : ScheduleLifecycleActions {
    override suspend fun completeFromSchedule(programId: String) {
        val program = ownedLiveProgram(programId) ?: return
        if (program.lifecycle != Lifecycle.Known.ACTIVE.code) return
        if (programs.move(program, LifecycleChange.COMPLETE, startDay = null)) {
            database.planRevision.incrementAndGet()
        }
    }

    override suspend fun restoreActiveFromSchedule(programId: String) {
        val program = ownedLiveProgram(programId) ?: return
        if (program.lifecycle != Lifecycle.Known.COMPLETED.code) return
        programs.writeLifecycle(program, Lifecycle.Known.ACTIVE)
        database.planRevision.incrementAndGet()
    }

    override suspend fun isActiveOwnProgram(programId: String): Boolean =
        ownedLiveProgram(programId)?.lifecycle == Lifecycle.Known.ACTIVE.code

    private suspend fun ownedLiveProgram(programId: String): ProgramEntity? =
        database.programDao().findByIdIncludingDeleted(programId)?.takeIf {
            it.deletedAt == null && it.defaultKey == null
        }
}
