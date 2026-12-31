package dk.rohden.denz.data.workout

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface MachineNoteDao {
    @Query("SELECT * FROM machine_setting_note WHERE id IN (:ids) AND deleted_at IS NULL")
    fun observe(ids: List<String>): Flow<List<MachineSettingNoteEntity>>

    @Query("SELECT * FROM machine_setting_note WHERE id = :id")
    suspend fun findIncludingDeleted(id: String): MachineSettingNoteEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(note: MachineSettingNoteEntity)

    @Update
    suspend fun update(note: MachineSettingNoteEntity)
}
