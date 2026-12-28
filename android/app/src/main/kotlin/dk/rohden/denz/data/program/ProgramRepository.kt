package dk.rohden.denz.data.program

import android.os.LocaleList
import androidx.room.withTransaction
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
import kotlinx.coroutines.flow.conflate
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

/** A plan as it was stored at [revision], which every plan write raises. */
data class PlanSnapshot(
    val program: Program?,
    val revision: Long = 0,
)

private val PLAN_TABLES =
    arrayOf("program", "program_phase", "program_day", "program_session", "program_block", "program_set")

interface PlanSource {
    /** The user's programs, in no particular order. */
    fun observeSummaries(): Flow<List<ProgramSummary>>

    /** The default programs, none while the user has them hidden. */
    fun observeCatalogue(): Flow<List<ProgramSummary>>

    /** The program is null when there is no such program. */
    fun observePlan(programId: String): Flow<PlanSnapshot>

    /** Null when there is no such program. */
    fun observeTree(programId: String): Flow<Program?> =
        observePlan(programId).map { it.program }.distinctUntilChanged()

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

        // All tables are read in one transaction, so that a plan never shows only part of a write.
        override fun observePlan(programId: String): Flow<PlanSnapshot> {
            val stored =
                database.invalidationTracker
                    .createFlow(*PLAN_TABLES)
                    .conflate()
                    .map { read(programId) }
            return combine(stored, observeExercises()) { (rows, revision), exercises ->
                PlanSnapshot(rows?.let { PlanTreeBuilder.build(it.copy(exercises = exercises)) }, revision)
            }.distinctUntilChanged()
                .flowOn(dispatcher)
        }

        private suspend fun read(programId: String): Pair<PlanRows?, Long> =
            database.withTransaction {
                val program = database.programDao().findByIdIncludingDeleted(programId)?.takeIf { it.deletedAt == null }
                program?.let { database.planDao().liveRows(it) } to database.planRevision.get()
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
