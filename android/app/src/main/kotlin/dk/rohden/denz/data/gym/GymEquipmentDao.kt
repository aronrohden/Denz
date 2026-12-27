package dk.rohden.denz.data.gym

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class GymEquipmentCount(
    @ColumnInfo(name = "gym_id")
    val gymId: String,
    @ColumnInfo(name = "types")
    val types: Int,
)

@Dao
interface GymEquipmentDao {
    /** The available equipment types of each gym, without Bodyweight, which every gym has. */
    @Query(
        """
        SELECT g.gym_id, COUNT(*) AS types FROM gym_equipment g
        JOIN equipment e ON e.id = g.equipment_id AND e.deleted_at IS NULL
        WHERE g.deleted_at IS NULL AND g.available = 1 AND e.default_key IS NOT 'equipment.bodyweight'
        GROUP BY g.gym_id
        """,
    )
    fun observeAvailableCounts(): Flow<List<GymEquipmentCount>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(rows: List<GymEquipmentEntity>)
}
