package dk.rohden.denz.di

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.progress.ProgressSetReader
import dk.rohden.denz.data.user.UserPreferencesDao
import dk.rohden.denz.data.user.UserProfileDao
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context,
    ): DenzDatabase = Room.databaseBuilder(context, DenzDatabase::class.java, DenzDatabase.FILE_NAME).build()

    @Provides
    fun provideUserProfileDao(database: DenzDatabase): UserProfileDao = database.userProfileDao()

    @Provides
    fun provideUserPreferencesDao(database: DenzDatabase): UserPreferencesDao = database.userPreferencesDao()

    @Provides
    fun provideProgressSetReader(database: DenzDatabase): ProgressSetReader = database.progressSetReader()
}
