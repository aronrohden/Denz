package dk.rohden.denz.data.user

import android.content.Context
import android.os.LocaleList
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.isDirty
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.home.ui.OtherCard
import dk.rohden.denz.testing.FakeHomeStores
import dk.rohden.denz.testing.defaultContentImporter
import dk.rohden.denz.testing.loaded
import dk.rohden.denz.testing.newHomeViewModel
import dk.rohden.denz.testing.newTestScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class LocalUserStorageTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun userFlowsEmitNullUntilTheLocalUserIsCreated() =
        runBlocking(Dispatchers.IO) {
            val previousLocales = LocaleList.getDefault()
            LocaleList.setDefault(LocaleList(DANISH_LOCALE))
            val database = openInMemoryDatabase()
            val repositories = repositories(database)
            try {
                assertThat(repositories.localUser.observe().first() == null).isTrue()
                assertThat(repositories.preferences.observe().first() == null).isTrue()

                repositories.localUser.ensureLocalUser()

                assertThat(
                    repositories.localUser
                        .observe()
                        .first()
                        ?.displayName,
                ).isEqualTo(null)
                assertThat(
                    repositories.preferences
                        .observe()
                        .first()
                        ?.weightUnit,
                ).isEqualTo(WeightUnit.KG)
                assertThat(
                    repositories.preferences
                        .observe()
                        .first()
                        ?.distanceUnit,
                ).isEqualTo(DistanceUnit.KM)
            } finally {
                database.close()
                LocaleList.setDefault(previousLocales)
            }
        }

    @Test
    fun concurrentFirstLaunchCallersCreateOneUserAndKeepCreationRegionDefaults() =
        runBlocking(Dispatchers.IO) {
            val previousLocales = LocaleList.getDefault()
            LocaleList.setDefault(LocaleList(Locale.US))
            val database = openInMemoryDatabase()
            val repositories = repositories(database)
            try {
                val observedUserIds =
                    coroutineScope {
                        (1..32)
                            .map {
                                async(Dispatchers.IO) {
                                    repositories.localUser.ensureLocalUser()
                                    repositories.localUser
                                        .observe()
                                        .first()!!
                                        .id
                                }
                            }.map { it.await() }
                    }

                val profile = database.userProfileDao().findLive()!!
                val preferences = database.userPreferencesDao().findLive()!!
                assertThat(observedUserIds.distinct().size).isEqualTo(1)
                assertThat(database.liveRowCount("user_profile")).isEqualTo(1)
                assertThat(database.liveRowCount("user_preferences")).isEqualTo(1)
                assertThat(preferences.weightUnit).isEqualTo(WeightUnit.LB.code)
                assertThat(preferences.distanceUnit).isEqualTo(DistanceUnit.MI.code)

                LocaleList.setDefault(LocaleList(DANISH_LOCALE))
                repositories.localUser.ensureLocalUser()

                assertThat(database.userProfileDao().findLive()!!.id).isEqualTo(profile.id)
                assertThat(database.userPreferencesDao().findLive()!!.weightUnit).isEqualTo(WeightUnit.LB.code)
                assertThat(database.userPreferencesDao().findLive()!!.distanceUnit).isEqualTo(DistanceUnit.MI.code)
                assertThat(database.liveRowCount("user_profile")).isEqualTo(1)
                assertThat(database.liveRowCount("user_preferences")).isEqualTo(1)
            } finally {
                database.close()
                LocaleList.setDefault(previousLocales)
            }
        }

    @Test
    fun displayNameAndUnitsSurviveDatabaseReopenAndTimezoneChange() =
        runBlocking(Dispatchers.IO) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val previousTimeZone = TimeZone.getDefault()
            val previousLocales = LocaleList.getDefault()
            val createdAt = Instant.parse("2026-12-15T08:00:00Z")
            LocaleList.setDefault(LocaleList(DANISH_LOCALE))
            context.deleteDatabase(TEST_DATABASE)
            var database = openFileDatabase(context)
            try {
                var repositories =
                    repositories(database, Clock.fixed(createdAt, TimeZone.getTimeZone("UTC").toZoneId()))
                repositories.localUser.ensureLocalUser()
                repositories.localUser.setDisplayName("Aron")
                repositories.preferences.setWeightUnit(WeightUnit.LB)
                repositories.preferences.setDistanceUnit(DistanceUnit.MI)
                val storedProfile = database.userProfileDao().findLive()!!
                val storedPreferences = database.userPreferencesDao().findLive()!!
                assertThat(storedProfile.createdAt).isEqualTo(createdAt)

                database.close()
                TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
                database = openFileDatabase(context)
                repositories = repositories(database, Clock.fixed(createdAt, TimeZone.getTimeZone("UTC").toZoneId()))

                val reopenedUser = repositories.localUser.observe().first()!!
                val reopenedProfile = database.userProfileDao().findLive()!!
                val reopenedPreferences = repositories.preferences.observe().first()!!
                val reopenedPreferencesEntity = database.userPreferencesDao().findLive()!!
                assertThat(reopenedUser.id).isEqualTo(storedProfile.id)
                assertThat(reopenedUser.displayName).isEqualTo("Aron")
                assertThat(reopenedProfile.createdAt).isEqualTo(storedProfile.createdAt)
                assertThat(reopenedProfile.displayNameChangedAt).isEqualTo(storedProfile.displayNameChangedAt)
                assertThat(reopenedProfile.isDirty()).isTrue()
                assertThat(reopenedPreferences.weightUnit).isEqualTo(WeightUnit.LB)
                assertThat(reopenedPreferences.distanceUnit).isEqualTo(DistanceUnit.MI)
                assertThat(reopenedPreferencesEntity.createdAt).isEqualTo(storedPreferences.createdAt)
                assertThat(
                    reopenedPreferencesEntity.weightUnitChangedAt,
                ).isEqualTo(storedPreferences.weightUnitChangedAt)
                assertThat(
                    reopenedPreferencesEntity.distanceUnitChangedAt,
                ).isEqualTo(storedPreferences.distanceUnitChangedAt)
                assertThat(reopenedPreferencesEntity.isDirty()).isTrue()
                assertThat(database.liveRowCount("user_profile")).isEqualTo(1)
                assertThat(database.liveRowCount("user_preferences")).isEqualTo(1)
            } finally {
                database.close()
                TimeZone.setDefault(previousTimeZone)
                LocaleList.setDefault(previousLocales)
                context.deleteDatabase(TEST_DATABASE)
            }
        }

    @Test
    fun preferenceWriteCreatesTheLocalUserBeforeUpdatingUnits() =
        runBlocking(Dispatchers.IO) {
            val previousLocales = LocaleList.getDefault()
            LocaleList.setDefault(LocaleList(DANISH_LOCALE))
            val database = openInMemoryDatabase()
            val repositories = repositories(database)
            try {
                repositories.preferences.setWeightUnit(WeightUnit.LB)

                assertThat(
                    repositories.localUser
                        .observe()
                        .first()
                        ?.displayName,
                ).isEqualTo(null)
                assertThat(
                    repositories.preferences
                        .observe()
                        .first()
                        ?.weightUnit,
                ).isEqualTo(WeightUnit.LB)
                assertThat(database.liveRowCount("user_profile")).isEqualTo(1)
                assertThat(database.liveRowCount("user_preferences")).isEqualTo(1)
            } finally {
                database.close()
                LocaleList.setDefault(previousLocales)
            }
        }

    @Test
    fun distanceWriteCreatesTheLocalUserBeforeUpdatingUnits() =
        runBlocking(Dispatchers.IO) {
            val previousLocales = LocaleList.getDefault()
            LocaleList.setDefault(LocaleList(DANISH_LOCALE))
            val database = openInMemoryDatabase()
            val repositories = repositories(database)
            try {
                repositories.preferences.setDistanceUnit(DistanceUnit.MI)

                assertThat(
                    repositories.localUser
                        .observe()
                        .first()
                        ?.displayName,
                ).isEqualTo(null)
                assertThat(
                    repositories.preferences
                        .observe()
                        .first()
                        ?.distanceUnit,
                ).isEqualTo(DistanceUnit.MI)
                assertThat(database.liveRowCount("user_profile")).isEqualTo(1)
                assertThat(database.liveRowCount("user_preferences")).isEqualTo(1)
            } finally {
                database.close()
                LocaleList.setDefault(previousLocales)
            }
        }

    @Test
    fun displayNameWriteCreatesTheLocalUserBeforeUpdatingTheProfile() =
        runBlocking(Dispatchers.IO) {
            val previousLocales = LocaleList.getDefault()
            LocaleList.setDefault(LocaleList(DANISH_LOCALE))
            val database = openInMemoryDatabase()
            val repositories = repositories(database)
            try {
                repositories.localUser.setDisplayName("Aron")

                assertThat(
                    repositories.localUser
                        .observe()
                        .first()
                        ?.displayName,
                ).isEqualTo("Aron")
                assertThat(
                    repositories.preferences
                        .observe()
                        .first()
                        ?.weightUnit,
                ).isEqualTo(WeightUnit.KG)
                assertThat(database.liveRowCount("user_profile")).isEqualTo(1)
                assertThat(database.liveRowCount("user_preferences")).isEqualTo(1)
            } finally {
                database.close()
                LocaleList.setDefault(previousLocales)
            }
        }

    @Test
    fun initializerCreatesUserOnItsApplicationScope() =
        runBlocking(Dispatchers.IO) {
            val database = openInMemoryDatabase()
            val repositories = repositories(database)
            val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val queue = LocalUserWriteQueue(applicationScope)
            val dataStore =
                PreferenceDataStoreFactory.create(scope = applicationScope) {
                    temporaryFolder.newFile("initializer.preferences_pb")
                }
            val context = ApplicationProvider.getApplicationContext<Context>()
            val defaultContent = defaultContentImporter(context, database, dataStore, queue, Clock.systemUTC())
            val wiper =
                LocalDataWiper(queue, database, dataStore, repositories.localUser, defaultContent, Dispatchers.IO) {}
            try {
                LocalUserInitializer(queue, wiper, repositories.localUser) {}.initialize()

                val createdUser =
                    withTimeout(INITIALIZATION_TIMEOUT_MILLIS) {
                        repositories.localUser.observe().first { it != null }
                    }
                assertThat(createdUser?.id).isEqualTo(database.userProfileDao().findLive()!!.id)
                assertThat(createdUser?.displayName).isEqualTo(null)
                assertThat(database.liveRowCount("user_profile")).isEqualTo(1)
            } finally {
                applicationScope.cancel()
                database.close()
            }
        }

    @Test
    fun homeHasUsableStateWhileTheLocalUserIsNotStored() =
        runBlocking(Dispatchers.IO) {
            val database = openInMemoryDatabase()
            val repositories = repositories(database)
            try {
                assertThat(repositories.localUser.observe().first() == null).isTrue()

                val stores =
                    FakeHomeStores(emitInitially = false).apply {
                        emitUser(null)
                        emitPreferences()
                        emitDevice()
                    }
                val homeScope = newTestScope()
                val homeState = newHomeViewModel(stores, homeScope).uiState.value
                homeScope.cancel()

                assertThat(homeState.workoutLive == false).isTrue()
                assertThat(homeState.loaded.otherCards == listOf(OtherCard.Welcome)).isTrue()
            } finally {
                database.close()
            }
        }

    private fun openInMemoryDatabase(): DenzDatabase =
        Room
            .inMemoryDatabaseBuilder(
                ApplicationProvider.getApplicationContext(),
                DenzDatabase::class.java,
            ).build()

    private fun openFileDatabase(context: Context): DenzDatabase =
        Room.databaseBuilder(context, DenzDatabase::class.java, TEST_DATABASE).build()

    private fun repositories(
        database: DenzDatabase,
        clock: Clock = Clock.fixed(CREATED_AT, TimeZone.getTimeZone("UTC").toZoneId()),
    ): Repositories {
        val nextId = AtomicInteger()
        val localUserRepository =
            LocalUserRepository(
                database = database,
                clock = clock,
                idGenerator = IdGenerator { "local-user-test-${nextId.incrementAndGet()}" },
            )
        return Repositories(
            localUser = localUserRepository,
            preferences = UserPreferencesRepository(database, localUserRepository, clock),
        )
    }

    private data class Repositories(
        val localUser: LocalUserRepository,
        val preferences: UserPreferencesRepository,
    )

    private companion object {
        const val TEST_DATABASE = "local-user-storage-test.db"
        const val INITIALIZATION_TIMEOUT_MILLIS = 5_000L
        val DANISH_LOCALE = Locale.forLanguageTag("da-DK")
        val CREATED_AT = Instant.parse("2026-12-15T08:00:00Z")
    }
}

private suspend fun DenzDatabase.liveRowCount(table: String): Int =
    openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table WHERE deleted_at IS NULL").use { cursor ->
        check(cursor.moveToFirst())
        cursor.getInt(0)
    }
