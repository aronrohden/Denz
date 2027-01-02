package dk.rohden.denz.data.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import dk.rohden.denz.data.gym.GymDao
import dk.rohden.denz.data.gym.GymEntity
import dk.rohden.denz.data.gym.GymEquipmentEntity
import dk.rohden.denz.data.gym.GymInventoryDao
import dk.rohden.denz.data.gym.GymPlateEntity
import dk.rohden.denz.data.masterdata.EquipmentDao
import dk.rohden.denz.data.masterdata.EquipmentEntity
import dk.rohden.denz.data.masterdata.ExerciseDao
import dk.rohden.denz.data.masterdata.ExerciseEntity
import dk.rohden.denz.data.masterdata.ExerciseEquipmentOptionDao
import dk.rohden.denz.data.masterdata.ExerciseEquipmentOptionEntity
import dk.rohden.denz.data.masterdata.ExerciseUsageDao
import dk.rohden.denz.data.masterdata.MuscleGroupDao
import dk.rohden.denz.data.masterdata.MuscleGroupEntity
import dk.rohden.denz.data.masterdata.VariationDao
import dk.rohden.denz.data.masterdata.VariationEntity
import dk.rohden.denz.data.program.PlanDao
import dk.rohden.denz.data.program.ProgramBlockEntity
import dk.rohden.denz.data.program.ProgramDao
import dk.rohden.denz.data.program.ProgramDayEntity
import dk.rohden.denz.data.program.ProgramEntity
import dk.rohden.denz.data.program.ProgramPhaseEntity
import dk.rohden.denz.data.program.ProgramSessionEntity
import dk.rohden.denz.data.program.ProgramSetEntity
import dk.rohden.denz.data.progress.ProgressSetReader
import dk.rohden.denz.data.records.RecordDao
import dk.rohden.denz.data.schedule.ProgramRunDao
import dk.rohden.denz.data.schedule.ProgramRunEntity
import dk.rohden.denz.data.schedule.ScheduleDecisionDao
import dk.rohden.denz.data.schedule.ScheduleDecisionEntity
import dk.rohden.denz.data.user.UserPreferencesDao
import dk.rohden.denz.data.user.UserPreferencesEntity
import dk.rohden.denz.data.user.UserProfileDao
import dk.rohden.denz.data.user.UserProfileEntity
import dk.rohden.denz.data.workout.AbandonedWorkoutDao
import dk.rohden.denz.data.workout.HistoryDao
import dk.rohden.denz.data.workout.MachineNoteDao
import dk.rohden.denz.data.workout.MachineSettingNoteEntity
import dk.rohden.denz.data.workout.WorkoutDao
import dk.rohden.denz.data.workout.WorkoutExerciseEntity
import dk.rohden.denz.data.workout.WorkoutLogEntity
import dk.rohden.denz.data.workout.WorkoutReferenceDao
import dk.rohden.denz.data.workout.WorkoutSetEntity
import dk.rohden.denz.sync.data.SyncRejectionEntity
import dk.rohden.denz.sync.data.SyncStateDao
import dk.rohden.denz.sync.data.SyncStateEntity
import java.util.concurrent.atomic.AtomicLong

@Database(
    entities = [
        UserProfileEntity::class,
        UserPreferencesEntity::class,
        SyncStateEntity::class,
        SyncRejectionEntity::class,
        MuscleGroupEntity::class,
        EquipmentEntity::class,
        VariationEntity::class,
        ExerciseEntity::class,
        ExerciseEquipmentOptionEntity::class,
        GymEntity::class,
        GymEquipmentEntity::class,
        GymPlateEntity::class,
        ProgramEntity::class,
        ProgramPhaseEntity::class,
        ProgramDayEntity::class,
        ProgramSessionEntity::class,
        ProgramBlockEntity::class,
        ProgramSetEntity::class,
        ProgramRunEntity::class,
        ScheduleDecisionEntity::class,
        WorkoutLogEntity::class,
        WorkoutExerciseEntity::class,
        WorkoutSetEntity::class,
        MachineSettingNoteEntity::class,
    ],
    version = 10,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10),
    ],
    exportSchema = true,
)
@TypeConverters(InstantConverter::class)
// Room wants one accessor per DAO, so the number of functions grows with the tables.
@Suppress("TooManyFunctions")
abstract class DenzDatabase : RoomDatabase() {
    /** Counts the plan writes of this process, so that a reader knows which of them its rows include. */
    val planRevision = AtomicLong()

    abstract fun userProfileDao(): UserProfileDao

    abstract fun userPreferencesDao(): UserPreferencesDao

    abstract fun syncStateDao(): SyncStateDao

    abstract fun muscleGroupDao(): MuscleGroupDao

    abstract fun equipmentDao(): EquipmentDao

    abstract fun variationDao(): VariationDao

    abstract fun exerciseDao(): ExerciseDao

    abstract fun exerciseUsageDao(): ExerciseUsageDao

    abstract fun exerciseOptionDao(): ExerciseEquipmentOptionDao

    abstract fun gymDao(): GymDao

    abstract fun gymInventoryDao(): GymInventoryDao

    abstract fun programDao(): ProgramDao

    abstract fun planDao(): PlanDao

    abstract fun programRunDao(): ProgramRunDao

    abstract fun scheduleDecisionDao(): ScheduleDecisionDao

    abstract fun workoutDao(): WorkoutDao

    abstract fun abandonedWorkoutDao(): AbandonedWorkoutDao

    abstract fun historyDao(): HistoryDao

    abstract fun recordDao(): RecordDao

    abstract fun progressSetReader(): ProgressSetReader

    abstract fun workoutReferenceDao(): WorkoutReferenceDao

    abstract fun machineNoteDao(): MachineNoteDao

    companion object {
        const val FILE_NAME = "denz.db"
    }
}
