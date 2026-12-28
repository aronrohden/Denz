package dk.rohden.denz.data.program

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.ExerciseReferenceCheck
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject

/**
 * An exercise that a block of a live program plans is referred to, catalogue programs included. Options are not: a
 * block whose option is gone falls back to another one.
 */
class ProgramExerciseReferenceCheck
    @Inject
    constructor(
        private val database: DenzDatabase,
    ) : ExerciseReferenceCheck {
        override fun observeExerciseReferenced(exerciseId: String): Flow<Boolean> =
            database.planDao().observeExercisePlanned(exerciseId)

        override fun observeOptionReferenced(optionId: String): Flow<Boolean> = flowOf(false)
    }
