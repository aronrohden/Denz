package dk.rohden.denz.data.user

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import dk.rohden.denz.data.sync.SyncedRecord
import java.time.Instant

@Entity(tableName = "user_preferences")
data class UserPreferencesEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    override val id: String,
    @ColumnInfo(name = "created_at")
    override val createdAt: Instant,
    @ColumnInfo(name = "updated_at")
    override val updatedAt: Instant,
    @ColumnInfo(name = "deleted_at")
    override val deletedAt: Instant?,
    @ColumnInfo(name = "local_revision")
    override val localRevision: Long,
    @ColumnInfo(name = "synced_revision", defaultValue = "0")
    override val syncedRevision: Long = 0,
    @ColumnInfo(name = "weight_unit")
    val weightUnit: String,
    @ColumnInfo(name = "weight_unit_changed_at")
    val weightUnitChangedAt: Instant,
    @ColumnInfo(name = "distance_unit")
    val distanceUnit: String,
    @ColumnInfo(name = "distance_unit_changed_at")
    val distanceUnitChangedAt: Instant,
    @ColumnInfo(name = "pb_min_reps_default", defaultValue = "1")
    val pbMinRepsDefault: Int,
    @ColumnInfo(name = "pb_min_reps_default_changed_at", defaultValue = "0")
    val pbMinRepsDefaultChangedAt: Instant,
    @ColumnInfo(name = "recovery_mode", defaultValue = "'warn'")
    val recoveryMode: String = "warn",
    @ColumnInfo(name = "recovery_mode_changed_at", defaultValue = "0")
    val recoveryModeChangedAt: Instant = Instant.EPOCH,
    @ColumnInfo(name = "cross_program_recovery", defaultValue = "0")
    val crossProgramRecovery: Boolean = false,
    @ColumnInfo(name = "cross_program_recovery_changed_at", defaultValue = "0")
    val crossProgramRecoveryChangedAt: Instant = Instant.EPOCH,
    @ColumnInfo(name = "show_default_exercises", defaultValue = "1")
    val showDefaultExercises: Boolean,
    @ColumnInfo(name = "show_default_exercises_changed_at", defaultValue = "0")
    val showDefaultExercisesChangedAt: Instant,
    @ColumnInfo(name = "show_default_programs", defaultValue = "1")
    val showDefaultPrograms: Boolean,
    @ColumnInfo(name = "show_default_programs_changed_at", defaultValue = "0")
    val showDefaultProgramsChangedAt: Instant,
    @ColumnInfo(name = "default_gym_id")
    val defaultGymId: String?,
    @ColumnInfo(name = "default_gym_id_changed_at", defaultValue = "0")
    val defaultGymIdChangedAt: Instant,
    @ColumnInfo(name = "auto_finish_inactivity", defaultValue = "1")
    val autoFinishInactivity: Boolean = true,
    @ColumnInfo(name = "auto_finish_inactivity_changed_at", defaultValue = "0")
    val autoFinishInactivityChangedAt: Instant = Instant.EPOCH,
    @ColumnInfo(name = "auto_finish_inactivity_seconds", defaultValue = "10800")
    val autoFinishInactivitySeconds: Double = 10_800.0,
    @ColumnInfo(name = "auto_finish_inactivity_seconds_changed_at", defaultValue = "0")
    val autoFinishInactivitySecondsChangedAt: Instant = Instant.EPOCH,
    @ColumnInfo(name = "auto_finish_midnight", defaultValue = "1")
    val autoFinishMidnight: Boolean = true,
    @ColumnInfo(name = "auto_finish_midnight_changed_at", defaultValue = "0")
    val autoFinishMidnightChangedAt: Instant = Instant.EPOCH,
    @ColumnInfo(name = "auto_finish_new_start", defaultValue = "1")
    val autoFinishNewStart: Boolean = true,
    @ColumnInfo(name = "auto_finish_new_start_changed_at", defaultValue = "0")
    val autoFinishNewStartChangedAt: Instant = Instant.EPOCH,
) : SyncedRecord
