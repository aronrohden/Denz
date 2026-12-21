package dk.rohden.denz.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import dk.rohden.denz.data.user.UserPreferencesDao
import dk.rohden.denz.data.user.UserPreferencesEntity
import dk.rohden.denz.data.user.UserProfileDao
import dk.rohden.denz.data.user.UserProfileEntity

@Database(
    entities = [UserProfileEntity::class, UserPreferencesEntity::class],
    version = 1,
    exportSchema = true,
)
@TypeConverters(InstantConverter::class)
abstract class DenzDatabase : RoomDatabase() {
    abstract fun userProfileDao(): UserProfileDao

    abstract fun userPreferencesDao(): UserPreferencesDao

    companion object {
        const val FILE_NAME = "denz.db"
    }
}
