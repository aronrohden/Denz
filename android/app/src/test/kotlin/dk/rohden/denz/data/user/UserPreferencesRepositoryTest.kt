package dk.rohden.denz.data.user

import android.content.Context
import android.os.LocaleList
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.device.DevicePreferences
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.data.sync.isDirty
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class UserPreferencesRepositoryTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun devicePreferencesStaySeparateFromRoomRecordsWhileUnitChangesUpdateUserPreferences() =
        runBlocking(Dispatchers.IO) {
            val previousLocales = LocaleList.getDefault()
            LocaleList.setDefault(LocaleList(DANISH_LOCALE))
            val database = openInMemoryDatabase()
            val repositories = repositories(database)
            val devicePreferencesScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val devicePreferencesDataStore =
                PreferenceDataStoreFactory.create(scope = devicePreferencesScope) {
                    temporaryFolder.newFile("device.preferences_pb")
                }
            val devicePreferences = DevicePreferencesRepository(devicePreferencesDataStore)
            try {
                repositories.localUser.ensureLocalUser()
                val profileBeforeDeviceWrites = database.userProfileDao().findLive()!!
                val preferencesBeforeDeviceWrites = database.userPreferencesDao().findLive()!!

                devicePreferences.setTheme(ThemePreference.DARK)
                devicePreferences.setWelcomeCardHandled(true)

                assertThat(devicePreferences.observe().first())
                    .isEqualTo(DevicePreferences(ThemePreference.DARK, true))
                assertThat(database.userProfileDao().findLive()).isEqualTo(profileBeforeDeviceWrites)
                assertThat(database.userPreferencesDao().findLive()).isEqualTo(preferencesBeforeDeviceWrites)

                repositories.preferences.setWeightUnit(WeightUnit.LB)

                val preferencesAfterUnitChange = database.userPreferencesDao().findLive()!!
                assertThat(database.userProfileDao().findLive()).isEqualTo(profileBeforeDeviceWrites)
                assertThat(preferencesAfterUnitChange.weightUnit).isEqualTo(WeightUnit.LB.code)
                assertThat(preferencesAfterUnitChange.weightUnitChangedAt)
                    .isEqualTo(preferencesBeforeDeviceWrites.weightUnitChangedAt.plusMillis(1))
                assertThat(preferencesAfterUnitChange.localRevision)
                    .isEqualTo(preferencesBeforeDeviceWrites.localRevision + 1)
                assertThat(preferencesAfterUnitChange.isDirty()).isTrue()
            } finally {
                devicePreferencesScope.cancel()
                database.close()
                LocaleList.setDefault(previousLocales)
            }
        }

    @Test
    fun unitWritesTrackTheirOwnChangeTimeAndNoOpWritesLeaveTheRowUnchanged() =
        runBlocking(Dispatchers.IO) {
            val previousLocales = LocaleList.getDefault()
            LocaleList.setDefault(LocaleList(DANISH_LOCALE))
            val database = openInMemoryDatabase()
            val repositories = repositories(database)
            try {
                repositories.localUser.ensureLocalUser()
                val created = database.userPreferencesDao().findLive()!!
                database.userPreferencesDao().update(created.copy(syncedRevision = created.localRevision))
                val clean = database.userPreferencesDao().findLive()!!

                repositories.preferences.setWeightUnit(WeightUnit.LB)

                val weightChanged = database.userPreferencesDao().findLive()!!
                assertThat(weightChanged.weightUnit).isEqualTo(WeightUnit.LB.code)
                assertThat(weightChanged.weightUnitChangedAt).isEqualTo(clean.weightUnitChangedAt.plusMillis(1))
                assertThat(weightChanged.distanceUnitChangedAt).isEqualTo(clean.distanceUnitChangedAt)
                assertThat(weightChanged.localRevision).isEqualTo(clean.localRevision + 1)
                assertThat(weightChanged.updatedAt).isEqualTo(clean.updatedAt.plusMillis(1))
                assertThat(weightChanged.isDirty()).isTrue()

                repositories.preferences.setWeightUnit(WeightUnit.LB)

                assertThat(database.userPreferencesDao().findLive()).isEqualTo(weightChanged)

                repositories.preferences.setDistanceUnit(DistanceUnit.MI)

                val distanceChanged = database.userPreferencesDao().findLive()!!
                assertThat(distanceChanged.weightUnitChangedAt).isEqualTo(weightChanged.weightUnitChangedAt)
                assertThat(distanceChanged.distanceUnitChangedAt).isEqualTo(clean.distanceUnitChangedAt.plusMillis(1))
                assertThat(distanceChanged.localRevision).isEqualTo(weightChanged.localRevision + 1)
                assertThat(distanceChanged.updatedAt).isEqualTo(weightChanged.updatedAt.plusMillis(1))
                assertThat(distanceChanged.isDirty()).isTrue()
            } finally {
                database.close()
                LocaleList.setDefault(previousLocales)
            }
        }

    @Test
    fun thePbMinimumRepsStartsAtOneAndAChangeWorksSignedOutAndStaysToBeUploaded() =
        runBlocking(Dispatchers.IO) {
            val database = openInMemoryDatabase()
            val repositories = repositories(database)
            try {
                repositories.localUser.ensureLocalUser()
                val created = database.userPreferencesDao().findLive()!!
                assertThat(created.pbMinRepsDefault).isEqualTo(1)
                assertThat(created.pbMinRepsDefaultChangedAt).isEqualTo(created.createdAt)
                database.userPreferencesDao().update(created.copy(syncedRevision = created.localRevision))

                repositories.preferences.setPbMinRepsDefault(5)

                val changed = database.userPreferencesDao().findLive()!!
                assertThat(changed.pbMinRepsDefault).isEqualTo(5)
                assertThat(changed.pbMinRepsDefaultChangedAt)
                    .isEqualTo(created.pbMinRepsDefaultChangedAt.plusMillis(1))
                assertThat(changed.weightUnitChangedAt).isEqualTo(created.weightUnitChangedAt)
                assertThat(changed.isDirty()).isTrue()
                assertThat(
                    repositories.preferences
                        .observe()
                        .first()!!
                        .pbMinRepsDefault,
                ).isEqualTo(5)

                repositories.preferences.setPbMinRepsDefault(5)

                assertThat(database.userPreferencesDao().findLive()).isEqualTo(changed)
                assertFailure { repositories.preferences.setPbMinRepsDefault(0) }
                assertFailure { repositories.preferences.setPbMinRepsDefault(51) }
                assertThat(database.userPreferencesDao().findLive()).isEqualTo(changed)

                database.userPreferencesDao().update(changed.copy(pbMinRepsDefault = 0))
                assertThat(
                    repositories.preferences
                        .observe()
                        .first()!!
                        .pbMinRepsDefault,
                ).isEqualTo(1)
            } finally {
                database.close()
            }
        }

    @Test
    fun theDefaultContentIsShownUntilTheUserHidesItAndAChangeStaysToBeUploaded() =
        runBlocking(Dispatchers.IO) {
            val database = openInMemoryDatabase()
            val repositories = repositories(database)

            suspend fun observed() = repositories.preferences.observe().first()!!
            try {
                repositories.localUser.ensureLocalUser()
                val created = database.userPreferencesDao().findLive()!!
                assertThat(observed().showDefaultExercises).isTrue()
                assertThat(observed().showDefaultPrograms).isTrue()
                database.userPreferencesDao().update(created.copy(syncedRevision = created.localRevision))

                repositories.preferences.setShowDefaultExercises(false)
                repositories.preferences.setShowDefaultPrograms(false)

                val changed = database.userPreferencesDao().findLive()!!
                assertThat(changed.showDefaultExercises).isFalse()
                assertThat(changed.showDefaultExercisesChangedAt)
                    .isEqualTo(created.showDefaultExercisesChangedAt.plusMillis(1))
                assertThat(changed.showDefaultPrograms).isFalse()
                assertThat(changed.showDefaultProgramsChangedAt)
                    .isEqualTo(created.showDefaultProgramsChangedAt.plusMillis(1))
                assertThat(changed.isDirty()).isTrue()
                assertThat(observed().showDefaultExercises).isFalse()
                assertThat(observed().showDefaultPrograms).isFalse()

                // As pulled from a row that was sent without the fields.
                database.userPreferencesDao().update(
                    changed.copy(
                        showDefaultExercisesChangedAt = Instant.EPOCH,
                        showDefaultProgramsChangedAt = Instant.EPOCH,
                    ),
                )
                assertThat(observed().showDefaultExercises).isTrue()
                assertThat(observed().showDefaultPrograms).isTrue()
            } finally {
                database.close()
            }
        }

    @Test
    fun recoverySettingsDefaultToUnchosenValuesAndTrackChangesIndependently() =
        runBlocking(Dispatchers.IO) {
            val database = openInMemoryDatabase()
            val repositories = repositories(database)
            try {
                repositories.localUser.ensureLocalUser()
                val created = database.userPreferencesDao().findLive()!!
                assertThat(created.recoveryMode).isEqualTo(RecoveryMode.WARN.code)
                assertThat(created.recoveryModeChangedAt).isEqualTo(Instant.EPOCH)
                assertThat(created.crossProgramRecovery).isFalse()
                assertThat(created.crossProgramRecoveryChangedAt).isEqualTo(Instant.EPOCH)
                assertThat(
                    repositories.preferences
                        .observe()
                        .first()
                        ?.recoveryMode,
                ).isEqualTo(RecoveryMode.WARN)
                assertThat(
                    repositories.preferences
                        .observe()
                        .first()
                        ?.crossProgramRecovery,
                ).isEqualTo(false)
                database.userPreferencesDao().update(created.copy(syncedRevision = created.localRevision))

                repositories.preferences.setRecoveryMode(RecoveryMode.REFUSE)

                val recoveryChanged = database.userPreferencesDao().findLive()!!
                assertThat(recoveryChanged.recoveryMode).isEqualTo(RecoveryMode.REFUSE.code)
                assertThat(recoveryChanged.recoveryModeChangedAt).isEqualTo(CREATED_AT)
                assertThat(recoveryChanged.crossProgramRecoveryChangedAt).isEqualTo(Instant.EPOCH)
                assertThat(recoveryChanged.isDirty()).isTrue()
                assertThat(
                    repositories.preferences
                        .observe()
                        .first()
                        ?.recoveryMode,
                ).isEqualTo(RecoveryMode.REFUSE)

                repositories.preferences.setCrossProgramRecovery(true)

                val crossProgramChanged = database.userPreferencesDao().findLive()!!
                assertThat(crossProgramChanged.crossProgramRecovery).isTrue()
                assertThat(crossProgramChanged.crossProgramRecoveryChangedAt).isEqualTo(CREATED_AT)
                assertThat(crossProgramChanged.recoveryModeChangedAt).isEqualTo(recoveryChanged.recoveryModeChangedAt)
                assertThat(crossProgramChanged.localRevision).isEqualTo(recoveryChanged.localRevision + 1)
                assertThat(
                    repositories.preferences
                        .observe()
                        .first()
                        ?.crossProgramRecovery,
                ).isEqualTo(true)
            } finally {
                database.close()
            }
        }

    @Test
    fun anUnknownRecoveryModeReadsAsWarnWithoutChangingTheStoredCode() =
        runBlocking(Dispatchers.IO) {
            val database = openInMemoryDatabase()
            val repositories = repositories(database)
            try {
                repositories.localUser.ensureLocalUser()
                val created = database.userPreferencesDao().findLive()!!
                database.userPreferencesDao().update(created.copy(recoveryMode = "future-mode"))

                assertThat(
                    repositories.preferences
                        .observe()
                        .first()
                        ?.recoveryMode,
                ).isEqualTo(RecoveryMode.WARN)
                assertThat(database.userPreferencesDao().findLive()?.recoveryMode).isEqualTo("future-mode")

                repositories.preferences.setRecoveryMode(RecoveryMode.WARN)

                val changed = database.userPreferencesDao().findLive()!!
                assertThat(changed.recoveryMode).isEqualTo(RecoveryMode.WARN.code)
                assertThat(changed.recoveryModeChangedAt).isEqualTo(CREATED_AT)
            } finally {
                database.close()
            }
        }

    @Test
    fun unknownStoredUnitCodesFallBackToKilogramsAndKilometres() =
        runBlocking(Dispatchers.IO) {
            val previousLocales = LocaleList.getDefault()
            LocaleList.setDefault(LocaleList(DANISH_LOCALE))
            val database = openInMemoryDatabase()
            val repositories = repositories(database)
            try {
                repositories.localUser.ensureLocalUser()
                val stored = database.userPreferencesDao().findLive()!!
                database.userPreferencesDao().update(
                    stored.copy(weightUnit = "unknown-weight", distanceUnit = "unknown-distance"),
                )

                val settings = repositories.preferences.observe().first()

                assertThat(settings?.weightUnit).isEqualTo(WeightUnit.KG)
                assertThat(settings?.distanceUnit).isEqualTo(DistanceUnit.KM)
            } finally {
                database.close()
                LocaleList.setDefault(previousLocales)
            }
        }

    @Test
    fun unitDefaultsSurviveAFileBackedDatabaseReopenAndARegionChange() =
        runBlocking(Dispatchers.IO) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val previousLocales = LocaleList.getDefault()
            LocaleList.setDefault(LocaleList(DANISH_LOCALE))
            context.deleteDatabase(TEST_DATABASE)
            var database = openFileDatabase(context)
            try {
                var repositories = repositories(database)
                repositories.localUser.ensureLocalUser()
                val createdPreferences = database.userPreferencesDao().findLive()!!
                assertThat(createdPreferences.weightUnit).isEqualTo(WeightUnit.KG.code)
                assertThat(createdPreferences.distanceUnit).isEqualTo(DistanceUnit.KM.code)

                database.close()
                LocaleList.setDefault(LocaleList(Locale.US))
                database = openFileDatabase(context)
                repositories = repositories(database)

                repositories.localUser.ensureLocalUser()
                val reopenedPreferences = database.userPreferencesDao().findLive()!!
                val emittedPreferences = repositories.preferences.observe().first()
                assertThat(emittedPreferences?.weightUnit).isEqualTo(WeightUnit.KG)
                assertThat(emittedPreferences?.distanceUnit).isEqualTo(DistanceUnit.KM)
                assertThat(reopenedPreferences.weightUnit).isEqualTo(createdPreferences.weightUnit)
                assertThat(reopenedPreferences.distanceUnit).isEqualTo(createdPreferences.distanceUnit)
            } finally {
                database.close()
                LocaleList.setDefault(previousLocales)
                context.deleteDatabase(TEST_DATABASE)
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

    private fun repositories(database: DenzDatabase): Repositories {
        val nextId = AtomicInteger()
        val localUserRepository =
            LocalUserRepository(
                database = database,
                clock = Clock.fixed(CREATED_AT, UTC),
                idGenerator = IdGenerator { "user-preferences-test-${nextId.incrementAndGet()}" },
            )
        return Repositories(
            localUserRepository,
            UserPreferencesRepository(database, localUserRepository, Clock.fixed(CREATED_AT, UTC)),
        )
    }

    private data class Repositories(
        val localUser: LocalUserRepository,
        val preferences: UserPreferencesRepository,
    )

    private companion object {
        const val TEST_DATABASE = "user-preferences-repository-test.db"
        val DANISH_LOCALE = Locale.forLanguageTag("da-DK")
        val CREATED_AT = Instant.parse("2026-12-15T08:00:00Z")
        val UTC = java.time.ZoneOffset.UTC
    }
}
