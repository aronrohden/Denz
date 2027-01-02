package dk.rohden.denz.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import assertk.assertions.isSameInstanceAs
import dagger.Module
import dagger.Provides
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.ExerciseReferenceCheck
import dk.rohden.denz.data.program.ProgramExerciseReferenceCheck
import dk.rohden.denz.data.progress.ProgressSetReader
import dk.rohden.denz.data.user.LocalUserEdits
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.user.UserPreferencesDao
import dk.rohden.denz.data.user.UserProfileDao
import dk.rohden.denz.data.workout.WorkoutExerciseReferenceCheck
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import javax.inject.Inject
import javax.inject.Singleton

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class HiltGraphTest {
    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @Inject
    lateinit var clock: Clock

    @Inject
    lateinit var idGenerator: IdGenerator

    @Inject
    lateinit var database: DenzDatabase

    @Inject
    lateinit var userProfileDao: UserProfileDao

    @Inject
    lateinit var userPreferencesDao: UserPreferencesDao

    @Inject
    lateinit var devicePreferences: DataStore<Preferences>

    @Inject
    @ApplicationScope
    lateinit var applicationScope: CoroutineScope

    @Inject
    @IoDispatcher
    lateinit var ioDispatcher: CoroutineDispatcher

    @Inject
    lateinit var localUserEdits: LocalUserEdits

    @Inject
    lateinit var localUserWriteQueue: LocalUserWriteQueue

    @Test
    fun editsShareTheOneLocalUserWriteQueue() {
        hiltRule.inject()

        assertThat(localUserEdits.queue).isSameInstanceAs(localUserWriteQueue)
    }

    @Inject
    lateinit var referenceChecks: Set<@JvmSuppressWildcards ExerciseReferenceCheck>

    // Later features contribute their checks.
    @Test
    fun programsAndWorkoutsReferToExercises() {
        hiltRule.inject()

        assertThat(referenceChecks.map { it::class })
            .containsExactly(ProgramExerciseReferenceCheck::class, WorkoutExerciseReferenceCheck::class)
    }

    @After
    fun closeDatabase() {
        // LocalUserEdits collects from Room on this scope, so it must have stopped before the database closes.
        if (::applicationScope.isInitialized) {
            runBlocking { applicationScope.coroutineContext[Job]?.cancelAndJoin() }
        }
        if (::database.isInitialized) database.close()
    }

    @Test
    fun hiltResolvesReplaceableTimeDatabaseAndDaoBindings() {
        hiltRule.inject()

        assertThat(clock.instant()).isEqualTo(FAKE_INSTANT)
        assertThat(idGenerator.newId()).isEqualTo(FAKE_ID)
        assertThat(userProfileDao).isEqualTo(database.userProfileDao())
        assertThat(userPreferencesDao).isEqualTo(database.userPreferencesDao())
        // The store lives as long as the test JVM, so an earlier app start may have written to it.
        runBlocking { devicePreferences.edit { it.clear() } }
        assertThat(runBlocking { devicePreferences.data.first() }).isEqualTo(emptyPreferences())
        assertThat(applicationScope.coroutineContext[Job]).isNotEqualTo(null)
        assertThat(ioDispatcher).isEqualTo(Dispatchers.IO)
    }

    companion object {
        val FAKE_INSTANT = Instant.parse("2026-01-01T00:00:00Z")
        const val FAKE_ID = "00000000-0000-4000-8000-000000000001"
    }
}

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [TimeModule::class, ClockModule::class])
object FakeTimeModule {
    @Provides
    @Singleton
    fun provideClock(): Clock = Clock.fixed(HiltGraphTest.FAKE_INSTANT, ZoneOffset.UTC)

    @Provides
    @Singleton
    fun provideIdGenerator(): IdGenerator = IdGenerator { HiltGraphTest.FAKE_ID }
}

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [DatabaseModule::class])
object FakeDatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context,
    ): DenzDatabase = Room.inMemoryDatabaseBuilder(context, DenzDatabase::class.java).build()

    @Provides
    fun provideUserProfileDao(database: DenzDatabase): UserProfileDao = database.userProfileDao()

    @Provides
    fun provideUserPreferencesDao(database: DenzDatabase): UserPreferencesDao = database.userPreferencesDao()

    @Provides
    fun provideProgressSetReader(database: DenzDatabase): ProgressSetReader = database.progressSetReader()
}
