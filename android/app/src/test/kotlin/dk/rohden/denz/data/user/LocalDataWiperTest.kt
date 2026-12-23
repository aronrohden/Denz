package dk.rohden.denz.data.user

import android.content.Context
import android.os.LocaleList
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.device.DevicePreferences
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class LocalDataWiperTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val previousLocales = LocaleList.getDefault()
    private val ids = AtomicInteger()
    private var killPoint: KillPoint? = null

    private lateinit var scope: CoroutineScope
    private lateinit var database: DenzDatabase
    private lateinit var dataStore: KillableDataStore
    private lateinit var localUser: LocalUserRepository
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var device: DevicePreferencesRepository
    private lateinit var queue: LocalUserWriteQueue
    private lateinit var edits: LocalUserEdits
    private lateinit var wiper: LocalDataWiper

    @Before
    fun open() {
        LocaleList.setDefault(LocaleList(Locale.forLanguageTag("da-DK")))
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        database =
            Room
                .databaseBuilder(
                    ApplicationProvider.getApplicationContext<Context>(),
                    DenzDatabase::class.java,
                    File(temporaryFolder.root, "denz.db").path,
                ).build()
        dataStore =
            KillableDataStore(
                PreferenceDataStoreFactory.create(scope = scope) {
                    File(temporaryFolder.root, "device.preferences_pb")
                },
            )
        val clock = Clock.fixed(Instant.parse("2026-12-15T08:00:00Z"), ZoneOffset.UTC)
        localUser =
            LocalUserRepository(
                database,
                clock,
                IdGenerator {
                    killAt(KillPoint.BEFORE_NEW_USER)
                    "wiper-${ids.incrementAndGet()}"
                },
            )
        preferences = UserPreferencesRepository(database, localUser, clock)
        device = DevicePreferencesRepository(dataStore)
        queue = LocalUserWriteQueue(scope)
        edits = LocalUserEdits(localUser, preferences, queue)
        wiper = LocalDataWiper(queue, database, dataStore, localUser, Dispatchers.IO)
    }

    @After
    fun tearDown() {
        shutDown()
        LocaleList.setDefault(previousLocales)
    }

    @Test
    fun removalLeavesOneNewLocalUserWithDefaultsAndKeepsTheTheme() =
        test {
            val oldId = storeUserData()

            val result = wiper.wipe { it[ACCOUNT_KEY] = "stored" }

            assertThat(result).isEqualTo(WipeResult.REMOVED)
            assertFreshUser(oldId)
            assertThat(device.observe().first()).isEqualTo(DevicePreferences(ThemePreference.DARK, false))
            assertThat(stored()[ACCOUNT_KEY]).isEqualTo("stored")
            assertThat(removalPending()).isFalse()
        }

    @Test
    fun removalLeavesNoRecordOrTombstoneBehind() =
        test {
            val oldId = storeUserData()
            val profile = checkNotNull(database.userProfileDao().findLive())
            database.userProfileDao().insert(profile.copy(id = "tombstone", deletedAt = profile.createdAt))

            wiper.wipe { }

            assertThat(database.userProfileDao().findByIdIncludingDeleted("tombstone")).isNull()
            assertThat(database.userProfileDao().findByIdIncludingDeleted(oldId)).isNull()
            assertThat(rowCount("user_profile")).isEqualTo(1)
            assertThat(rowCount("user_preferences")).isEqualTo(1)
            assertThat(rowCount("user_profile WHERE deleted_at IS NOT NULL")).isEqualTo(0)
            assertThat(rowCount("user_preferences WHERE deleted_at IS NOT NULL")).isEqualTo(0)
        }

    @Test
    fun aConditionThatNoLongerHoldsChangesNothing() =
        test {
            storeUserData()
            val profile = database.userProfileDao().findLive()
            val units = database.userPreferencesDao().findLive()
            val before = stored()

            val result = wiper.wipe(condition = { false }) { it[ACCOUNT_KEY] = "stored" }

            assertThat(result).isEqualTo(WipeResult.CONDITION_NOT_MET)
            assertThat(database.userProfileDao().findLive()).isEqualTo(profile)
            assertThat(database.userPreferencesDao().findLive()).isEqualTo(units)
            assertThat(stored()).isEqualTo(before)
        }

    @Test
    fun theConditionSeesAnEditQueuedBeforeTheRemoval() =
        test {
            storeUserData()

            edits.name.save("Eva")
            val result = wiper.wipe(condition = { localUser.observe().first()?.displayName != "Eva" }) { }

            assertThat(result).isEqualTo(WipeResult.CONDITION_NOT_MET)
            assertThat(localUser.observe().first()?.displayName).isEqualTo("Eva")
        }

    @Test
    fun anEditMadeDuringARemovalBelongsToTheNewUser() =
        test {
            val oldId = storeUserData()
            val removing = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val wipe =
                scope.async {
                    wiper.wipe(
                        condition = {
                            removing.complete(Unit)
                            release.await()
                            true
                        },
                    ) { }
                }
            removing.await()

            edits.name.save("Eva")
            release.complete(Unit)
            wipe.await()
            drain()

            val user = checkNotNull(localUser.observe().first())
            assertThat(user.id).isNotEqualTo(oldId)
            assertThat(user.displayName).isEqualTo("Eva")
            assertThat(
                edits.name.state
                    .first { it.value == "Eva" }
                    .value,
            ).isEqualTo("Eva")
        }

    @Test
    fun aKillBeforeTheChoiceIsStoredLeavesEverythingUnchanged() =
        test {
            val oldId = storeUserData()
            killPoint = KillPoint.BEFORE_MARKER

            killed()
            restart()

            assertThat(localUser.observe().first()).isEqualTo(LocalUser(oldId, "Aron"))
            assertThat(preferences.observe().first()).isEqualTo(UserPreferences(WeightUnit.LB, DistanceUnit.MI))
            assertThat(stored()[ACCOUNT_KEY]).isNull()
            assertThat(removalPending()).isFalse()
        }

    @Test
    fun aKillRightAfterTheChoiceIsStoredIsFinishedAtTheNextLaunch() = assertRecoveredAfterKillAt(KillPoint.AFTER_MARKER)

    @Test
    fun aKillBetweenClearingAndCreatingTheNewUserIsFinishedAtTheNextLaunch() =
        assertRecoveredAfterKillAt(KillPoint.BEFORE_NEW_USER)

    @Test
    fun aKillBeforeTheRemovalIsMarkedDoneIsFinishedAtTheNextLaunch() = assertRecoveredAfterKillAt(KillPoint.BEFORE_DONE)

    @Test
    fun aKillAfterTheRemovalIsDoneRepeatsNothingAtTheNextLaunch() =
        test {
            storeUserData()
            wiper.wipe { }
            val newUser = localUser.observe().first()

            restart()

            assertThat(localUser.observe().first()).isEqualTo(newUser)
            assertThat(removalPending()).isFalse()
        }

    @Test
    fun anEditSubmittedAtStartupIsAppliedAfterTheInterruptedRemoval() =
        test {
            val oldId = storeUserData()
            killPoint = KillPoint.AFTER_MARKER
            killed()
            shutDown()
            open()

            LocalUserInitializer(queue, wiper, localUser).initialize()
            edits.name.save("Eva")
            drain()

            val user = checkNotNull(localUser.observe().first())
            assertThat(user.id).isNotEqualTo(oldId)
            assertThat(user.displayName).isEqualTo("Eva")
            assertThat(rowCount("user_profile")).isEqualTo(1)
        }

    @Test
    fun aDatabaseThatRefusesKeepsTheRemovalPendingUntilALaunchSucceeds() =
        test {
            val oldId = storeUserData()
            database.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER refuse BEFORE DELETE ON user_profile BEGIN SELECT RAISE(ABORT, 'refused'); END",
            )

            val result = wiper.wipe { it[ACCOUNT_KEY] = "stored" }

            assertThat(result).isEqualTo(WipeResult.INCOMPLETE)
            assertThat(removalPending()).isTrue()
            assertThat(stored()[ACCOUNT_KEY]).isEqualTo("stored")
            assertThat(localUser.observe().first()).isEqualTo(LocalUser(oldId, "Aron"))

            restart()
            assertThat(removalPending()).isTrue()
            assertThat(localUser.observe().first()).isEqualTo(LocalUser(oldId, "Aron"))

            database.openHelper.writableDatabase.execSQL("DROP TRIGGER refuse")
            restart()

            assertFreshUser(oldId)
            assertThat(removalPending()).isFalse()
        }

    @Test
    fun aChoiceThatCannotBeStoredRemovesNothingAndIsReported() =
        test {
            val oldId = storeUserData()
            dataStore.failWrites = true

            val failure = runCatching { wiper.wipe { } }.exceptionOrNull()

            assertThat(failure is IOException).isTrue()
            assertThat(localUser.observe().first()).isEqualTo(LocalUser(oldId, "Aron"))
        }

    private fun assertRecoveredAfterKillAt(point: KillPoint) =
        test {
            val oldId = storeUserData()
            killPoint = point

            killed()
            assertThat(removalPending()).isTrue()
            restart()

            assertFreshUser(oldId)
            assertThat(device.observe().first()).isEqualTo(DevicePreferences(ThemePreference.DARK, false))
            assertThat(stored()[ACCOUNT_KEY]).isEqualTo("stored")
            assertThat(removalPending()).isFalse()
        }

    private fun test(block: suspend () -> Unit) {
        runBlocking { withTimeout(WAIT_MILLIS) { block() } }
    }

    private suspend fun killed() {
        val failure = runCatching { wiper.wipe { it[ACCOUNT_KEY] = "stored" } }.exceptionOrNull()
        assertThat(failure is Killed).isTrue()
    }

    private fun killAt(point: KillPoint) {
        if (killPoint == point) throw Killed()
    }

    private suspend fun restart() {
        shutDown()
        open()
        LocalUserInitializer(queue, wiper, localUser).initialize()
        drain()
    }

    private fun shutDown() {
        killPoint = null
        runBlocking { scope.coroutineContext[Job]?.cancelAndJoin() }
        database.close()
    }

    private suspend fun drain() = queue.submit { }

    private suspend fun storeUserData(): String {
        localUser.setDisplayName("Aron")
        preferences.setWeightUnit(WeightUnit.LB)
        preferences.setDistanceUnit(DistanceUnit.MI)
        device.setTheme(ThemePreference.DARK)
        device.setWelcomeCardHandled(true)
        return checkNotNull(localUser.observe().first()).id
    }

    private suspend fun assertFreshUser(oldId: String) {
        val user = checkNotNull(localUser.observe().first())
        assertThat(user.id).isNotEqualTo(oldId)
        assertThat(user.displayName).isNull()
        assertThat(preferences.observe().first()).isEqualTo(UserPreferences(WeightUnit.KG, DistanceUnit.KM))
        assertThat(rowCount("user_profile")).isEqualTo(1)
        assertThat(rowCount("user_preferences")).isEqualTo(1)
    }

    private suspend fun stored(): Preferences = dataStore.data.first()

    private suspend fun removalPending(): Boolean = stored()[LocalDataWiper.REMOVAL_PENDING_KEY] == true

    private fun rowCount(table: String): Int =
        database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use { cursor ->
            check(cursor.moveToFirst())
            cursor.getInt(0)
        }

    private enum class KillPoint {
        BEFORE_MARKER,
        AFTER_MARKER,
        BEFORE_NEW_USER,
        BEFORE_DONE,
    }

    // An Error, so that no recovery code of the app runs after it, as after a killed process.
    private class Killed : Error()

    private inner class KillableDataStore(
        private val delegate: DataStore<Preferences>,
    ) : DataStore<Preferences> by delegate {
        var failWrites = false

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            if (failWrites) throw IOException("refused")
            val removing = delegate.data.first()[LocalDataWiper.REMOVAL_PENDING_KEY] == true
            killAt(if (removing) KillPoint.BEFORE_DONE else KillPoint.BEFORE_MARKER)
            val updated = delegate.updateData(transform)
            if (!removing && updated[LocalDataWiper.REMOVAL_PENDING_KEY] == true) killAt(KillPoint.AFTER_MARKER)
            return updated
        }
    }

    private companion object {
        const val WAIT_MILLIS = 10_000L
        val ACCOUNT_KEY = stringPreferencesKey("test_account")
    }
}
