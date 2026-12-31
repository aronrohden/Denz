package dk.rohden.denz.data.workout

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.ExerciseReferenceCheck
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/** An exercise or option that a workout logged or planned is referred to, until the workout is discarded. */
class WorkoutExerciseReferenceCheck
    @Inject
    constructor(
        private val database: DenzDatabase,
    ) : ExerciseReferenceCheck {
        override fun observeExerciseReferenced(exerciseId: String): Flow<Boolean> =
            database.workoutReferenceDao().observeExerciseLogged(exerciseId)

        override fun observeOptionReferenced(optionId: String): Flow<Boolean> =
            database.workoutReferenceDao().observeOptionLogged(optionId)
    }
