package dk.rohden.denz.data.program

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.metadata
import dk.rohden.denz.data.masterdata.unlessWriteFails
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.data.sync.deleteRecord
import dk.rohden.denz.data.sync.restoreRecord
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.program.MAX_PHASES
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.ids
import dk.rohden.denz.domain.program.validatePlanName
import dk.rohden.denz.domain.program.validateProgramName
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

/**
 * Writes are queued before the call returns and are finished also when nobody waits for them, one at a time in the
 * order of the calls.
 */
interface PlanEditing {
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
}

private fun validName(name: String?): String? =
    name?.let { requireNotNull(validatePlanName(it) as? NameResult.Valid).name.ifEmpty { null } }

private fun List<String>.placed(
    id: String,
    index: Int,
): List<String> = (this - id).toMutableList().apply { add(index.coerceIn(0, size), id) }

private suspend fun PlanDao.updateAll(rows: PlanEntities) =
    update(rows.phases, rows.days, rows.sessions, rows.blocks, rows.sets)

/** The only writer of the program tables. */
class PlanWriter
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val queue: LocalUserWriteQueue,
        private val clock: Clock,
        private val ids: IdGenerator,
    ) : PlanEditing {
        override fun createBlank(name: String): Deferred<String?> =
            enqueue<String?>(failed = null) {
                val valid = validateProgramName(name) as? NameResult.Valid ?: return@enqueue null
                val now = clock.instant()
                val program = newProgram(ids.newId(), valid.name, now)
                val phase = newPhase(ids.newId(), program.id, position = 0, now)
                val day = newDay(ids.newId(), program.id, phase.id, position = 0, now)
                database.programDao().insert(program)
                database.planDao().insertPhases(listOf(phase))
                database.planDao().insertDays(listOf(day))
                database.planDao().insertSessions(
                    listOf(newSession(ids.newId(), program.id, day.id, position = 0, now)),
                )
                program.id
            }

        override fun write(
            programId: String,
            edit: PlanEdit,
        ): Deferred<Boolean> =
            enqueue(failed = false) {
                val program = database.programDao().findByIdIncludingDeleted(programId)
                if (program == null || program.deletedAt != null || program.defaultKey != null) {
                    false
                } else {
                    apply(program, edit)
                    true
                }
            }

        // An edit that cannot be stored throws, which leaves nothing of its transaction behind.
        private suspend fun apply(
            program: ProgramEntity,
            edit: PlanEdit,
        ) {
            val id = program.id
            when (edit) {
                is PlanEdit.Batch -> edit.edits.forEach { apply(program, it) }
                is PlanEdit.SetProgramName -> rename(program, edit.name)
                is PlanEdit.InsertPhase -> insertPhase(id, edit.phase, edit.index)
                is PlanEdit.DeletePhase -> deletePhase(id, edit.phaseId)
                is PlanEdit.RestorePhase -> restorePhase(id, edit.phase, edit.index)
                is PlanEdit.SetPhaseName -> changePhase(id, edit.phaseId) { withName(validName(edit.name), it) }
                is PlanEdit.SetPhaseLength -> changePhase(id, edit.phaseId) { withLength(edit.length, it) }
                is PlanEdit.SetPhaseGap -> changePhase(id, edit.phaseId) { withGapDays(edit.gapDays, it) }
                is PlanEdit.Reorder -> orderPhases(id) { edit.orderedIds.filter(it::contains) + (it - edit.orderedIds) }
            }
        }

        private suspend fun rename(
            program: ProgramEntity,
            name: String,
        ) {
            val valid = requireNotNull(validateProgramName(name) as? NameResult.Valid)
            changeField(program.metadata(), program.name, valid.name, program.nameChangedAt, clock.instant())?.let {
                database.programDao().update(
                    program.copy(
                        name = valid.name,
                        nameChangedAt = it.changedAt,
                        updatedAt = it.metadata.updatedAt,
                        localRevision = it.metadata.localRevision,
                    ),
                )
            }
        }

        private suspend fun insertPhase(
            programId: String,
            phase: Phase,
            index: Int,
        ) {
            check(database.planDao().livePhases(programId).size < MAX_PHASES)
            val rows = newPhaseRows(programId, phase, index, clock.instant())
            database.planDao().insertPhases(rows.phases)
            database.planDao().insertDays(rows.days)
            database.planDao().insertSessions(rows.sessions)
            database.planDao().insertBlocks(rows.blocks)
            database.planDao().insertSets(rows.sets)
            orderPhases(programId) { it.placed(phase.id, index) }
        }

        private suspend fun deletePhase(
            programId: String,
            phaseId: String,
        ) {
            check(database.planDao().livePhases(programId).any { it.id != phaseId })
            val now = clock.instant()
            val subtree = database.planDao().rows(programId).liveSubtree(phaseId)
            database.planDao().updateAll(subtree.withMetadata { deleteRecord(it, now) })
        }

        // Only what the phase had when it was deleted, so that what was deleted before stays deleted.
        private suspend fun restorePhase(
            programId: String,
            phase: Phase,
            index: Int,
        ) {
            val now = clock.instant()
            val deleted = database.planDao().rows(programId).only(phase.ids())
            database.planDao().updateAll(deleted.withMetadata { restoreRecord(it, now) })
            orderPhases(programId) { it.placed(phase.id, index) }
        }

        private suspend fun changePhase(
            programId: String,
            phaseId: String,
            change: ProgramPhaseEntity.(Instant) -> ProgramPhaseEntity,
        ) {
            val phase = database.planDao().livePhases(programId).single { it.id == phaseId }
            database.planDao().updateAll(PlanEntities(phases = listOf(phase.change(clock.instant()))))
        }

        private suspend fun orderPhases(
            programId: String,
            order: (List<String>) -> List<String>,
        ) {
            val phases = database.planDao().livePhases(programId).sortedWith(compareBy({ it.position }, { it.id }))
            val places = order(phases.map { it.id }).withIndex().associate { it.value to it.index }
            val now = clock.instant()
            val placed = phases.map { it to it.withPosition(places.getValue(it.id), now) }
            val moved = placed.filter { (old, new) -> old != new }.map { it.second }
            database.planDao().updateAll(PlanEntities(phases = moved))
        }

        private fun <T> enqueue(
            failed: T,
            write: suspend () -> T,
        ): Deferred<T> {
            val result = CompletableDeferred<T>()
            queue.enqueue {
                // Not with ?: inside the block, where null is a result of its own.
                val written = unlessWriteFails { Result.success(database.withTransaction { write() }) }
                result.complete(if (written == null) failed else written.getOrThrow())
            }
            return result
        }
    }
