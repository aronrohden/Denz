package dk.rohden.denz.data.program

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.PlanRows
import dk.rohden.denz.domain.program.PlanTreeBuilder
import dk.rohden.denz.domain.program.Program
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/** A program as a list shows it. */
data class ProgramSummary(
    val id: String,
    val name: String,
    val lifecycle: Lifecycle,
    val phases: Int,
    val days: Int,
)

interface PlanSource {
    /** The user's programs, in no particular order. */
    fun observeSummaries(): Flow<List<ProgramSummary>>

    /** Null when there is no such program. */
    fun observeTree(programId: String): Flow<Program?>
}

class ProgramRepository
    @Inject
    constructor(
        private val database: DenzDatabase,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) : PlanSource {
        override fun observeSummaries(): Flow<List<ProgramSummary>> =
            database
                .programDao()
                .observeSummaries()
                .map { rows ->
                    rows.map { ProgramSummary(it.id, it.name, Lifecycle.fromCode(it.lifecycle), it.phases, it.days) }
                }.flowOn(dispatcher)

        override fun observeTree(programId: String): Flow<Program?> {
            val dao = database.planDao()
            val items =
                combine(
                    dao.observePhases(programId),
                    dao.observeDays(programId),
                    dao.observeSessions(programId),
                    dao.observeBlocks(programId),
                    dao.observeSets(programId),
                ) { phases, days, sessions, blocks, sets ->
                    PlanRows(
                        program = null,
                        phases = phases.map { it.toRow() },
                        days = days.map { it.toRow() },
                        sessions = sessions.map { it.toRow() },
                        blocks = blocks.map { it.toRow() },
                        sets = sets.map { it.toRow() },
                    )
                }
            val exercises =
                combine(
                    database.exerciseDao().observeLive(),
                    database.exerciseOptionDao().observeLive(),
                    ::planExercises,
                )
            return combine(database.programDao().observeLive(programId), items, exercises) { program, rows, known ->
                PlanTreeBuilder.build(rows.copy(program = program?.toRow(), exercises = known))
            }.distinctUntilChanged()
                .flowOn(dispatcher)
        }
    }
