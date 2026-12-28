package dk.rohden.denz.data.program

import android.os.LocaleList
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.ExerciseLibrarySource
import dk.rohden.denz.data.user.toUserPreferences
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.PlanExercise
import dk.rohden.denz.domain.program.PlanRows
import dk.rohden.denz.domain.program.PlanTreeBuilder
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.defaultUnitsFor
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

    /** The default programs, none while the user has them hidden. */
    fun observeCatalogue(): Flow<List<ProgramSummary>>

    /** Null when there is no such program. */
    fun observeTree(programId: String): Flow<Program?>

    /** What plans need of the exercises, also of those that are not offered any more. */
    fun observeExercises(): Flow<List<PlanExercise>>

    /** The units the user reads and types targets in. */
    fun observeUnits(): Flow<UnitDefaults>
}

class ProgramRepository
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val library: ExerciseLibrarySource,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) : PlanSource {
        override fun observeSummaries(): Flow<List<ProgramSummary>> =
            database
                .programDao()
                .observeSummaries()
                .map { it.toSummaries() }
                .flowOn(dispatcher)

        override fun observeCatalogue(): Flow<List<ProgramSummary>> =
            combine(
                database.programDao().observeSummaries(catalogue = true),
                database.userPreferencesDao().observeLive(),
            ) { rows, preferences ->
                if (preferences?.toUserPreferences()?.showDefaultPrograms == false) emptyList() else rows.toSummaries()
            }.distinctUntilChanged()
                .flowOn(dispatcher)

        private fun List<ProgramSummaryRow>.toSummaries() =
            map { ProgramSummary(it.id, it.name, Lifecycle.fromCode(it.lifecycle), it.phases, it.days) }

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
            val program = database.programDao().observeLive(programId)
            return combine(program, items, observeExercises()) { stored, rows, exercises ->
                PlanTreeBuilder.build(rows.copy(program = stored?.toRow(), exercises = exercises))
            }.distinctUntilChanged()
                .flowOn(dispatcher)
        }

        override fun observeExercises(): Flow<List<PlanExercise>> =
            combine(library.observe(), database.equipmentDao().observeLive()) { known, equipment ->
                planExercises(known, equipment.associate { it.id to it.defaultIncrementKg })
            }.distinctUntilChanged()
                .flowOn(dispatcher)

        override fun observeUnits(): Flow<UnitDefaults> =
            database
                .userPreferencesDao()
                .observeLive()
                .map { stored ->
                    val preferences = stored?.toUserPreferences()
                    val defaults = defaultUnitsFor(LocaleList.getDefault()[0].country)
                    UnitDefaults(
                        preferences?.weightUnit ?: defaults.weightUnit,
                        preferences?.distanceUnit ?: defaults.distanceUnit,
                    )
                }.distinctUntilChanged()
                .flowOn(dispatcher)
    }
