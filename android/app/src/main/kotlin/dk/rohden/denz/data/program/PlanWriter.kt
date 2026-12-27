package dk.rohden.denz.data.program

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.metadata
import dk.rohden.denz.data.masterdata.unlessWriteFails
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.validateProgramName
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import java.time.Clock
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
                    when (edit) {
                        is PlanEdit.SetProgramName -> rename(program, edit.name)
                    }
                }
            }

        private suspend fun rename(
            program: ProgramEntity,
            name: String,
        ): Boolean {
            val valid = validateProgramName(name) as? NameResult.Valid ?: return false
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
            return true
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
