package dk.rohden.denz.data.masterdata

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Which muscle groups and variations the exercises use. */
@Dao
interface ExerciseUsageDao {
    @Query(
        """
        SELECT COUNT(*) FROM exercise
        WHERE deleted_at IS NULL
            AND (primary_muscle_id = :muscleId OR secondary_muscle_id = :muscleId OR tertiary_muscle_id = :muscleId)
        """,
    )
    fun observeMuscleUsage(muscleId: String): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM exercise
        WHERE deleted_at IS NULL
            AND (primary_muscle_id = :muscleId OR secondary_muscle_id = :muscleId OR tertiary_muscle_id = :muscleId)
        """,
    )
    suspend fun countMuscleUsage(muscleId: String): Int

    @Query(
        """
        SELECT primary_muscle_id FROM exercise WHERE deleted_at IS NULL AND primary_muscle_id IS NOT NULL
        UNION SELECT secondary_muscle_id FROM exercise WHERE deleted_at IS NULL AND secondary_muscle_id IS NOT NULL
        UNION SELECT tertiary_muscle_id FROM exercise WHERE deleted_at IS NULL AND tertiary_muscle_id IS NOT NULL
        """,
    )
    fun observeUsedMuscleIds(): Flow<List<String>>

    @Query(
        """
        SELECT COUNT(*) FROM exercise
        WHERE deleted_at IS NULL AND (variation_1_id = :variationId OR variation_2_id = :variationId)
        """,
    )
    fun observeVariationUsage(variationId: String): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM exercise
        WHERE deleted_at IS NULL AND (variation_1_id = :variationId OR variation_2_id = :variationId)
        """,
    )
    suspend fun countVariationUsage(variationId: String): Int

    @Query(
        """
        SELECT variation_1_id FROM exercise WHERE deleted_at IS NULL AND variation_1_id IS NOT NULL
        UNION SELECT variation_2_id FROM exercise WHERE deleted_at IS NULL AND variation_2_id IS NOT NULL
        """,
    )
    fun observeUsedVariationIds(): Flow<List<String>>
}
