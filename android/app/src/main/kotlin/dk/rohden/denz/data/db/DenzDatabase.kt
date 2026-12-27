package dk.rohden.denz.data.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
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
import dk.rohden.denz.data.user.UserPreferencesDao
import dk.rohden.denz.data.user.UserPreferencesEntity
import dk.rohden.denz.data.user.UserProfileDao
import dk.rohden.denz.data.user.UserProfileEntity
import dk.rohden.denz.sync.data.SyncRejectionEntity
import dk.rohden.denz.sync.data.SyncStateDao
import dk.rohden.denz.sync.data.SyncStateEntity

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
    ],
    version = 4,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
    ],
    exportSchema = true,
)
@TypeConverters(InstantConverter::class)
abstract class DenzDatabase : RoomDatabase() {
    abstract fun userProfileDao(): UserProfileDao

    abstract fun userPreferencesDao(): UserPreferencesDao

    abstract fun syncStateDao(): SyncStateDao

    abstract fun muscleGroupDao(): MuscleGroupDao

    abstract fun equipmentDao(): EquipmentDao

    abstract fun variationDao(): VariationDao

    abstract fun exerciseDao(): ExerciseDao

    abstract fun exerciseUsageDao(): ExerciseUsageDao

    abstract fun exerciseOptionDao(): ExerciseEquipmentOptionDao

    companion object {
        const val FILE_NAME = "denz.db"
    }
}
