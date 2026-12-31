package dk.rohden.denz.data.workout

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import dk.rohden.denz.data.sync.SyncedRecord
import java.time.Instant

@Entity(tableName = "workout_log", indices = [Index("run_id"), Index("started_at")])
data class WorkoutLogEntity(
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
    @ColumnInfo(name = "program_id")
    val programId: String?,
    @ColumnInfo(name = "program_id_changed_at")
    val programIdChangedAt: Instant,
    @ColumnInfo(name = "run_id")
    val runId: String?,
    @ColumnInfo(name = "run_id_changed_at")
    val runIdChangedAt: Instant,
    @ColumnInfo(name = "phase_id")
    val phaseId: String?,
    @ColumnInfo(name = "phase_id_changed_at")
    val phaseIdChangedAt: Instant,
    @ColumnInfo(name = "day_id")
    val dayId: String?,
    @ColumnInfo(name = "day_id_changed_at")
    val dayIdChangedAt: Instant,
    @ColumnInfo(name = "session_id")
    val sessionId: String?,
    @ColumnInfo(name = "session_id_changed_at")
    val sessionIdChangedAt: Instant,
    @ColumnInfo(name = "iteration")
    val iteration: Int?,
    @ColumnInfo(name = "iteration_changed_at")
    val iterationChangedAt: Instant,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "name_changed_at")
    val nameChangedAt: Instant,
    @ColumnInfo(name = "program_name")
    val programName: String?,
    @ColumnInfo(name = "program_name_changed_at")
    val programNameChangedAt: Instant,
    @ColumnInfo(name = "phase_name")
    val phaseName: String?,
    @ColumnInfo(name = "phase_name_changed_at")
    val phaseNameChangedAt: Instant,
    @ColumnInfo(name = "day_label")
    val dayLabel: String?,
    @ColumnInfo(name = "day_label_changed_at")
    val dayLabelChangedAt: Instant,
    @ColumnInfo(name = "started_at")
    val startedAt: Instant,
    @ColumnInfo(name = "started_at_changed_at")
    val startedAtChangedAt: Instant,
    @ColumnInfo(name = "zone_id")
    val zoneId: String,
    @ColumnInfo(name = "zone_id_changed_at")
    val zoneIdChangedAt: Instant,
    @ColumnInfo(name = "state")
    val state: String,
    @ColumnInfo(name = "state_changed_at")
    val stateChangedAt: Instant,
    @ColumnInfo(name = "finished_at")
    val finishedAt: Instant?,
    @ColumnInfo(name = "finished_at_changed_at")
    val finishedAtChangedAt: Instant,
    @ColumnInfo(name = "auto_finish_reason")
    val autoFinishReason: String?,
    @ColumnInfo(name = "auto_finish_reason_changed_at")
    val autoFinishReasonChangedAt: Instant,
    @ColumnInfo(name = "review_pending")
    val reviewPending: Boolean,
    @ColumnInfo(name = "review_pending_changed_at")
    val reviewPendingChangedAt: Instant,
    @ColumnInfo(name = "review_count")
    val reviewCount: Int,
    @ColumnInfo(name = "review_count_changed_at")
    val reviewCountChangedAt: Instant,
    @ColumnInfo(name = "last_activity_at")
    val lastActivityAt: Instant,
    @ColumnInfo(name = "last_activity_at_changed_at")
    val lastActivityAtChangedAt: Instant,
    @ColumnInfo(name = "owner_install_id")
    val ownerInstallId: String,
    @ColumnInfo(name = "owner_install_id_changed_at")
    val ownerInstallIdChangedAt: Instant,
    @ColumnInfo(name = "current_exercise_id")
    val currentExerciseId: String?,
    @ColumnInfo(name = "current_exercise_id_changed_at")
    val currentExerciseIdChangedAt: Instant,
    @ColumnInfo(name = "gym_id")
    val gymId: String?,
    @ColumnInfo(name = "gym_id_changed_at")
    val gymIdChangedAt: Instant,
    @ColumnInfo(name = "gym_name")
    val gymName: String?,
    @ColumnInfo(name = "gym_name_changed_at")
    val gymNameChangedAt: Instant,
    @ColumnInfo(name = "note")
    val note: String?,
    @ColumnInfo(name = "note_changed_at")
    val noteChangedAt: Instant,
) : SyncedRecord

@Entity(
    tableName = "workout_exercise",
    indices = [Index("workout_id"), Index("exercise_id"), Index("option_id"), Index("planned_option_id")],
)
data class WorkoutExerciseEntity(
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
    @ColumnInfo(name = "workout_id")
    val workoutId: String,
    @ColumnInfo(name = "workout_id_changed_at")
    val workoutIdChangedAt: Instant,
    @ColumnInfo(name = "position")
    val position: Int,
    @ColumnInfo(name = "position_changed_at")
    val positionChangedAt: Instant,
    @ColumnInfo(name = "exercise_id")
    val exerciseId: String,
    @ColumnInfo(name = "exercise_id_changed_at")
    val exerciseIdChangedAt: Instant,
    @ColumnInfo(name = "option_id")
    val optionId: String?,
    @ColumnInfo(name = "option_id_changed_at")
    val optionIdChangedAt: Instant,
    @ColumnInfo(name = "planned_option_id")
    val plannedOptionId: String?,
    @ColumnInfo(name = "planned_option_id_changed_at")
    val plannedOptionIdChangedAt: Instant,
    @ColumnInfo(name = "block_id")
    val blockId: String?,
    @ColumnInfo(name = "block_id_changed_at")
    val blockIdChangedAt: Instant,
    @ColumnInfo(name = "tracking_type")
    val trackingType: String,
    @ColumnInfo(name = "tracking_type_changed_at")
    val trackingTypeChangedAt: Instant,
    @ColumnInfo(name = "convention")
    val convention: String,
    @ColumnInfo(name = "convention_changed_at")
    val conventionChangedAt: Instant,
    @ColumnInfo(name = "plan_note")
    val planNote: String?,
    @ColumnInfo(name = "plan_note_changed_at")
    val planNoteChangedAt: Instant,
    @ColumnInfo(name = "note")
    val note: String?,
    @ColumnInfo(name = "note_changed_at")
    val noteChangedAt: Instant,
) : SyncedRecord

@Entity(tableName = "workout_set", indices = [Index("workout_id"), Index("exercise_entry_id")])
data class WorkoutSetEntity(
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
    @ColumnInfo(name = "workout_id")
    val workoutId: String,
    @ColumnInfo(name = "workout_id_changed_at")
    val workoutIdChangedAt: Instant,
    @ColumnInfo(name = "exercise_entry_id")
    val exerciseEntryId: String,
    @ColumnInfo(name = "exercise_entry_id_changed_at")
    val exerciseEntryIdChangedAt: Instant,
    @ColumnInfo(name = "position")
    val position: Int,
    @ColumnInfo(name = "position_changed_at")
    val positionChangedAt: Instant,
    @ColumnInfo(name = "kind")
    val kind: String,
    @ColumnInfo(name = "kind_changed_at")
    val kindChangedAt: Instant,
    @ColumnInfo(name = "status")
    val status: String,
    @ColumnInfo(name = "status_changed_at")
    val statusChangedAt: Instant,
    @ColumnInfo(name = "reps")
    val reps: Int?,
    @ColumnInfo(name = "reps_changed_at")
    val repsChangedAt: Instant,
    @ColumnInfo(name = "weight_kg")
    val weightKg: Double?,
    @ColumnInfo(name = "weight_kg_changed_at")
    val weightKgChangedAt: Instant,
    @ColumnInfo(name = "duration_seconds")
    val durationSeconds: Double?,
    @ColumnInfo(name = "duration_seconds_changed_at")
    val durationSecondsChangedAt: Instant,
    @ColumnInfo(name = "distance_m")
    val distanceM: Double?,
    @ColumnInfo(name = "distance_m_changed_at")
    val distanceMChangedAt: Instant,
    @ColumnInfo(name = "target_reps")
    val targetReps: Int?,
    @ColumnInfo(name = "target_reps_changed_at")
    val targetRepsChangedAt: Instant,
    @ColumnInfo(name = "target_weight_kg")
    val targetWeightKg: Double?,
    @ColumnInfo(name = "target_weight_kg_changed_at")
    val targetWeightKgChangedAt: Instant,
    @ColumnInfo(name = "target_duration_seconds")
    val targetDurationSeconds: Double?,
    @ColumnInfo(name = "target_duration_seconds_changed_at")
    val targetDurationSecondsChangedAt: Instant,
    @ColumnInfo(name = "target_distance_m")
    val targetDistanceM: Double?,
    @ColumnInfo(name = "target_distance_m_changed_at")
    val targetDistanceMChangedAt: Instant,
    @ColumnInfo(name = "cooldown_seconds")
    val cooldownSeconds: Double?,
    @ColumnInfo(name = "cooldown_seconds_changed_at")
    val cooldownSecondsChangedAt: Instant,
    @ColumnInfo(name = "completed_at")
    val completedAt: Instant?,
    @ColumnInfo(name = "completed_at_changed_at")
    val completedAtChangedAt: Instant,
    @ColumnInfo(name = "note")
    val note: String?,
    @ColumnInfo(name = "note_changed_at")
    val noteChangedAt: Instant,
) : SyncedRecord

/** One per exercise and gym, with an id derived from the two. */
@Entity(tableName = "machine_setting_note", indices = [Index("exercise_id"), Index("gym_id")])
data class MachineSettingNoteEntity(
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
    @ColumnInfo(name = "exercise_id")
    val exerciseId: String,
    @ColumnInfo(name = "exercise_id_changed_at")
    val exerciseIdChangedAt: Instant,
    @ColumnInfo(name = "gym_id")
    val gymId: String,
    @ColumnInfo(name = "gym_id_changed_at")
    val gymIdChangedAt: Instant,
    @ColumnInfo(name = "text")
    val text: String,
    @ColumnInfo(name = "text_changed_at")
    val textChangedAt: Instant,
) : SyncedRecord

/** A workout with all its rows, tombstoned ones included. */
data class WorkoutRows(
    @Embedded val log: WorkoutLogEntity,
    @Relation(parentColumn = "id", entityColumn = "workout_id")
    val exercises: List<WorkoutExerciseEntity>,
    @Relation(parentColumn = "id", entityColumn = "workout_id")
    val sets: List<WorkoutSetEntity>,
)

/** A working set of a finished workout with what places it. */
data class HistoryRow(
    val exerciseId: String,
    val optionId: String?,
    val plannedOptionId: String?,
    val workoutId: String,
    val startedAt: Instant,
    val entryPosition: Int,
    val setId: String,
    val setPosition: Int,
    val completedAt: Instant?,
    val status: String,
    val reps: Int?,
    val weightKg: Double?,
    val durationSeconds: Double?,
    val distanceM: Double?,
    val targetReps: Int?,
    val targetWeightKg: Double?,
    val targetDurationSeconds: Double?,
    val targetDistanceM: Double?,
    val trackingType: String,
    val convention: String,
)
