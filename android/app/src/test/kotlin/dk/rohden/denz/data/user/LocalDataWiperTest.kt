package dk.rohden.denz.data.user

import android.content.Context
import android.os.LocaleList
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.device.DevicePreferences
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.data.timer.RestTimerStore
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.di.PortableModule
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.notifications.DeviceWorkoutState
import dk.rohden.denz.notifications.NotificationCategory
import dk.rohden.denz.notifications.NotificationChannels
import dk.rohden.denz.notifications.NotificationGate
import dk.rohden.denz.notifications.NotificationPoster
import dk.rohden.denz.notifications.NotificationPrefs
import dk.rohden.denz.notifications.pinned.PinnedDismissal
import dk.rohden.denz.notifications.reminders.ReminderLedgerStore
import dk.rohden.denz.portable.data.PortableCaches
import dk.rohden.denz.portable.data.ShareFileStore
import dk.rohden.denz.testing.DEFAULT_COUNTS
import dk.rohden.denz.testing.MemoryDataStore
import dk.rohden.denz.testing.TestProcess
import dk.rohden.denz.testing.defaultContentImporter
import dk.rohden.denz.testing.importCache
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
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
        val context = ApplicationProvider.getApplicationContext<Context>()
        val defaultContent = defaultContentImporter(context, database, dataStore, queue, clock)
        val caches = PortableCaches(ShareFileStore(context, clock, Dispatchers.IO, scope), importCache(clock = clock))
        wiper = LocalDataWiper(queue, database, dataStore, localUser, defaultContent, Dispatchers.IO, caches)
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
    fun removalTakesTheSharedAndTheOpenedFilesWithIt() =
        test {
            storeUserData()
            val cache = ApplicationProvider.getApplicationContext<Context>().cacheDir
            val files =
                listOf("share/folder/Squat.denz.json", "import/opened.json").map { path ->
                    File(cache, path).apply {
                        parentFile?.mkdirs()
                        writeText("{}")
                    }
                }

            wiper.wipe { }

            assertThat(files.map { it.exists() }).containsExactly(false, false)
        }

    @Test
    fun removalTakesTheWorkoutStateOfTheDeviceAndKeepsThatThePermissionWasAsked() =
        test {
            storeUserData()
            val context = ApplicationProvider.getApplicationContext<Context>()
            val asked = booleanPreferencesKey("notif_permission_requested")
            val deviceState = MemoryDataStore()
            deviceState.edit {
                it[RestTimerStore.KEY] = "rest"
                it[ReminderLedgerStore.KEY] = "ledger"
                it[PinnedDismissal.KEY] = "workout"
                it[asked] = true
            }
            val prefs = NotificationPrefs(MemoryDataStore())
            val gate = NotificationGate(context, prefs, TestProcess().lifecycle, Dispatchers.Unconfined)
            val poster =
                NotificationPoster(context, prefs, gate, NotificationChannels(context), Dispatchers.IO)
            assertThat(poster.post(NotificationCategory.PINNED_SESSION) { title = "Push" }).isTrue()
            val clock = Clock.systemUTC()
            val caches =
                PortableCaches(ShareFileStore(context, clock, Dispatchers.IO, scope), importCache(clock = clock))
            val files = PortableModule.provideLocalFiles(caches, DeviceWorkoutState(deviceState, poster))
            val defaultContent = defaultContentImporter(context, database, dataStore, queue, clock)

            LocalDataWiper(queue, database, dataStore, localUser, defaultContent, Dispatchers.IO, files).wipe { }

            assertThat(
                deviceState.data
                    .first()
                    .asMap()
                    .keys
                    .map { it.name },
            ).containsExactly(asked.name)
            assertThat(poster.isShown(NotificationCategory.PINNED_SESSION)).isFalse()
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

            LocalUserInitializer(queue, wiper, localUser) {}.initialize()
            edits.name.save("Eva")
            drain()

            val user = checkNotNull(localUser.observe().first())
            assertThat(user.id).isNotEqualTo(oldId)
            assertThat(user.displayName).isEqualTo("Eva")
            assertThat(rowCount("user_profile")).isEqualTo(1)
        }

    @Test
    fun aDatabaseThatRefusesIsTriedAgainUntilItRecovers() =
        test {
            val oldId = storeUserData()
            refuseRemoval()

            val result = wiper.wipe { it[ACCOUNT_KEY] = "stored" }

            assertThat(result).isEqualTo(WipeResult.INCOMPLETE)
            assertThat(wiper.removalDelayed.value).isTrue()
            assertThat(removalPending()).isTrue()
            assertThat(stored()[ACCOUNT_KEY]).isEqualTo("stored")
            assertThat(localUser.observe().first()).isEqualTo(LocalUser(oldId, "Aron"))

            allowRemoval()
            drain()

            assertFreshUser(oldId)
            assertThat(removalPending()).isFalse()
            assertThat(wiper.removalDelayed.value).isFalse()
        }

    @Test
    fun anEditMadeWhileTheRemovalIsDelayedIsStoredAfterIt() =
        test {
            val oldId = storeUserData()
            refuseRemoval()
            wiper.wipe { }

            edits.name.save("Eva")

            assertThat(
                edits.name.state.value.value,
            ).isEqualTo("Eva")
            assertThat(localUser.observe().first()).isEqualTo(LocalUser(oldId, "Aron"))

            allowRemoval()
            drain()

            val user = checkNotNull(localUser.observe().first())
            assertThat(user.id).isNotEqualTo(oldId)
            assertThat(user.displayName).isEqualTo("Eva")
        }

    @Test
    fun theDelayIsReportedOncePerProcess() =
        test {
            storeUserData()
            refuseRemoval()
            wiper.wipe { }
            wiper.removalDelayShown()
            allowRemoval()
            drain()
            refuseRemoval()

            assertThat(wiper.wipe { }).isEqualTo(WipeResult.INCOMPLETE)

            assertThat(wiper.removalDelayed.value).isFalse()
            allowRemoval()
            drain()
        }

    @Test
    fun aPendingRemovalThatStillFailsAtTheNextLaunchKeepsBeingTried() =
        test {
            val oldId = storeUserData()
            refuseRemoval()
            wiper.wipe { }

            launchAgain()
            wiper.removalDelayed.first { it }

            assertThat(removalPending()).isTrue()
            assertThat(localUser.observe().first()).isEqualTo(LocalUser(oldId, "Aron"))

            allowRemoval()
            drain()

            assertFreshUser(oldId)
            assertThat(removalPending()).isFalse()
        }

    @Test
    fun anotherRemovalIsWithdrawnWhenItsTurnDoesNotComeInTime() =
        test {
            val oldId = storeUserData()
            refuseRemoval()
            wiper.wipe { }
            // Checks the app's limit, then shortens it so that the test does not sit through it.
            assertThat(wiper.removalWaitMillis).isEqualTo(15_000L)
            wiper.removalWaitMillis = 1_000L

            val failure = runCatching { wiper.wipe { it[ACCOUNT_KEY] = "second" } }.exceptionOrNull()

            assertThat(failure is IOException).isTrue()
            assertThat(stored()[ACCOUNT_KEY]).isNull()

            allowRemoval()
            drain()

            assertFreshUser(oldId)
            assertThat(stored()[ACCOUNT_KEY]).isNull()
            assertThat(removalPending()).isFalse()
        }

    @Test
    fun theRemovalIsTriedAgainAfterOneTwoAndFiveSecondsAndThenEveryTen() {
        assertThat((0..5).map(::removalRetryDelayMillis))
            .containsExactly(1_000L, 2_000L, 5_000L, 10_000L, 10_000L, 10_000L)
    }

    @Test
    fun aMarkerThatCannotBeReadHoldsEditsUntilThePendingRemovalIsFinished() =
        test {
            val oldId = storeUserData()
            killPoint = KillPoint.AFTER_MARKER
            killed()
            shutDown()
            open()
            dataStore.failReads = true

            LocalUserInitializer(queue, wiper, localUser) {}.initialize()
            edits.name.save("Eva")
            // Past the first repeated read.
            delay(removalRetryDelayMillis(0) + 500)

            assertThat(
                edits.name.state.value.value,
            ).isEqualTo("Eva")
            assertThat(localUser.observe().first()).isEqualTo(LocalUser(oldId, "Aron"))

            dataStore.failReads = false
            drain()

            val user = checkNotNull(localUser.observe().first())
            assertThat(user.id).isNotEqualTo(oldId)
            assertThat(user.displayName).isEqualTo("Eva")
            assertThat(removalPending()).isFalse()
        }

    @Test
    fun aDamagedMarkerFileHoldsNothingBack() =
        test {
            val oldId = storeUserData()
            shutDown()
            File(temporaryFolder.root, "device.preferences_pb").writeBytes(ByteArray(16) { -1 })
            open()

            LocalUserInitializer(queue, wiper, localUser) {}.initialize()
            edits.name.save("Eva")
            drain()

            assertThat(runCatching { stored() }.exceptionOrNull() is CorruptionException).isTrue()
            assertThat(localUser.observe().first()).isEqualTo(LocalUser(oldId, "Eva"))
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
        launchAgain()
        drain()
    }

    private fun launchAgain() {
        shutDown()
        open()
        LocalUserInitializer(queue, wiper, localUser) {}.initialize()
    }

    private fun refuseRemoval() {
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER refuse BEFORE DELETE ON user_profile BEGIN SELECT RAISE(ABORT, 'refused'); END",
        )
    }

    private fun allowRemoval() {
        database.openHelper.writableDatabase.execSQL("DROP TRIGGER refuse")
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
        assertDefaultContent()
    }

    // A removal takes the default content too, and it is offered again.
    private fun assertDefaultContent() {
        DEFAULT_COUNTS.forEach { (table, count) -> assertThat(rowCount(table), name = table).isEqualTo(count) }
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
        var failReads = false

        override val data: Flow<Preferences> =
            flow {
                if (failReads) throw IOException("unreadable")
                emitAll(delegate.data)
            }

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            if (failWrites) throw IOException("refused")
            val removing = delegate.data.first()[LocalDataWiper.REMOVAL_PENDING_KEY] == true
            if (!removing) killAt(KillPoint.BEFORE_MARKER)
            val updated =
                delegate.updateData { stored ->
                    transform(stored).also {
                        // Only the write that drops the record ends a removal.
                        if (removing && it[LocalDataWiper.REMOVAL_PENDING_KEY] != true) killAt(KillPoint.BEFORE_DONE)
                    }
                }
            if (!removing && updated[LocalDataWiper.REMOVAL_PENDING_KEY] == true) killAt(KillPoint.AFTER_MARKER)
            return updated
        }
    }

    private companion object {
        const val WAIT_MILLIS = 30_000L
        val ACCOUNT_KEY = stringPreferencesKey("test_account")
    }
}
