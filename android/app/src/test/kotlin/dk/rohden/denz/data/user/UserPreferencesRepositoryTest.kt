package dk.rohden.denz.data.user

import android.content.Context
import android.os.LocaleList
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class UserPreferencesRepositoryTest {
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
