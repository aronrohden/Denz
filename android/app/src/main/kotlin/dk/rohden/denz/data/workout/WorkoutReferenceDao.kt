package dk.rohden.denz.data.workout

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** What the live rows of live workouts refer to. */
@Dao
interface WorkoutReferenceDao {
    @Query(
        """
        SELECT EXISTS(SELECT 1 FROM workout_exercise e
        JOIN workout_log w ON w.id = e.workout_id
        WHERE e.exercise_id = :exerciseId AND e.deleted_at IS NULL AND w.deleted_at IS NULL)
        """,
    )
    fun observeExerciseLogged(exerciseId: String): Flow<Boolean>

    @Query(
        """
        SELECT EXISTS(SELECT 1 FROM workout_exercise e
        JOIN workout_log w ON w.id = e.workout_id
        WHERE (e.option_id = :optionId OR e.planned_option_id = :optionId) AND e.deleted_at IS NULL AND w.deleted_at IS NULL)
        """,
    )
    fun observeOptionLogged(optionId: String): Flow<Boolean>
}
