package dk.rohden.denz.testing

import android.content.Context
import android.os.LocaleList
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.device.DevicePreferences
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.device.ThemeApplier
import dk.rohden.denz.data.device.ThemeWriteQueue
import dk.rohden.denz.data.user.LocalUserEdits
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.user.UserPreferencesEntity
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.data.user.UserProfileEntity
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.AutoFinishSettings
import dk.rohden.denz.home.ui.HomeViewModel
import dk.rohden.denz.home.ui.RepositoryHomeStores
import dk.rohden.denz.notifications.NotificationGate
import dk.rohden.denz.notifications.NotificationPermission
import dk.rohden.denz.notifications.NotificationPrefs
import dk.rohden.denz.notifications.NotificationSettings
import dk.rohden.denz.profile.ui.ProfileViewModel
import dk.rohden.denz.settings.ui.SettingsViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

internal data class StoredWelcomeState(
    val displayName: String?,
    val weightUnit: WeightUnit,
    val distanceUnit: DistanceUnit,
    val welcomeCardHandled: Boolean,
)

/**
 * The production Room database and DataStore files in a folder, closed and reopened by [restart] to
 * stand in for an app restart. Reads in [stored] go through the repositories to the files.
 */
internal class HomeStorage(
    private val folder: File,
) {
    private val previousLocales: LocaleList = LocaleList.getDefault()
    private val ids = AtomicInteger()
    private lateinit var ioScope: CoroutineScope
    private lateinit var database: DenzDatabase
    private lateinit var localUser: LocalUserRepository
    private lateinit var preferences: UserPreferencesRepository
    private lateinit var device: DevicePreferencesRepository
    private lateinit var edits: LocalUserEdits
    private lateinit var notificationPrefs: NotificationPrefs
    private lateinit var notificationGate: NotificationGate
    private lateinit var deviceState: DataStore<Preferences>

    init {
        LocaleList.setDefault(LocaleList(Locale.forLanguageTag("da-DK")))
        open()
    }

    val scope: CoroutineScope get() = ioScope

    fun viewModel(
        initialUnits: UnitDefaults,
        observationScope: CoroutineScope? = ioScope,
    ): HomeViewModel =
        HomeViewModel(
            stores = RepositoryHomeStores(localUser, preferences, device),
            workouts = FakeHomeWorkouts(),
            schedule = FakeHomeSchedule(),
            savedState = SavedStateHandle(),
            writes = edits.queue,
            name = edits.name,
            units = edits.units,
            initialUnits = initialUnits,
            observationScope = observationScope,
        )

    fun profileViewModel(): ProfileViewModel = ProfileViewModel(edits, FakeProfileAccount())

    fun settingsViewModel(): SettingsViewModel {
        val themeWrites = ThemeWriteQueue(ioScope)
        val applier = ThemeApplier(device, ioScope, setApplicationNightMode = {}, themeWriteQueue = themeWrites)
        return SettingsViewModel(
            edits,
            device,
            applier,
            themeWrites,
            NoDefaultContentControls,
            preferences,
            notificationPrefs,
            notificationGate,
            NotificationPermission(deviceState, notificationPrefs, notificationGate, Dispatchers.IO),
        )
    }

    fun storedNotificationSettings(): NotificationSettings =
        runBlocking(Dispatchers.IO) { notificationPrefs.observe().first() }

    fun notificationPermissionRequested(): Boolean =
        runBlocking(Dispatchers.IO) {
            deviceState.data
                .first()
                .asMap()
                .values
                .contains(true)
        }

    fun storedAutoFinish(): AutoFinishSettings =
        runBlocking(Dispatchers.IO) { checkNotNull(preferences.observe().first()).autoFinish }

    fun storedDevicePreferences(): DevicePreferences = runBlocking(Dispatchers.IO) { device.observe().first() }

    fun withRoomWritesHeld(whileHeld: () -> Unit) {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        ioScope.launch {
            database.withTransaction {
                started.complete(Unit)
                release.await()
            }
        }
        try {
            await(started)
            whileHeld()
        } finally {
            release.complete(Unit)
        }
    }

    fun drainEdits() {
        val drained = CompletableDeferred<Unit>()
        edits.queue.enqueue { drained.complete(Unit) }
        await(drained)
    }

    fun storedRoomEdits(): Pair<UserProfileEntity, UserPreferencesEntity> =
        runBlocking(Dispatchers.IO) {
            withTimeout(WAIT_MILLIS) {
                checkNotNull(database.userProfileDao().findLive()) to
                    checkNotNull(database.userPreferencesDao().findLive())
            }
        }

    private fun await(signal: CompletableDeferred<Unit>) {
        runBlocking { withTimeout(WAIT_MILLIS) { signal.await() } }
    }

    fun stored(): StoredWelcomeState =
        runBlocking(Dispatchers.IO) {
            val user = localUser.observe().first()
            val units = preferences.observe().first()
            StoredWelcomeState(
                displayName = user?.displayName,
                weightUnit = units!!.weightUnit,
                distanceUnit = units.distanceUnit,
                welcomeCardHandled = device.observe().first().welcomeCardHandled,
            )
        }

    fun setNameElsewhere(displayName: String?) {
        runBlocking(Dispatchers.IO) { localUser.setDisplayName(displayName) }
    }

    fun restart() {
        shutDown()
        open()
    }

    fun close() {
        shutDown()
        LocaleList.setDefault(previousLocales)
    }

    private fun open() {
        ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        database =
            Room
                .databaseBuilder(
                    ApplicationProvider.getApplicationContext<Context>(),
                    DenzDatabase::class.java,
                    File(folder, "denz.db").path,
                ).build()
        val clock = Clock.fixed(CREATED_AT, ZoneOffset.UTC)
        localUser = LocalUserRepository(database, clock, IdGenerator { "home-storage-${ids.incrementAndGet()}" })
        preferences = UserPreferencesRepository(database, localUser, clock)
        val dataStore = PreferenceDataStoreFactory.create(scope = ioScope) { File(folder, "device.preferences_pb") }
        device = DevicePreferencesRepository(dataStore)
        notificationPrefs = NotificationPrefs(dataStore)
        notificationGate =
            NotificationGate(
                ApplicationProvider.getApplicationContext(),
                notificationPrefs,
                TestProcess().lifecycle,
                Dispatchers.IO,
            )
        deviceState = PreferenceDataStoreFactory.create(scope = ioScope) { File(folder, "state.preferences_pb") }
        runBlocking(Dispatchers.IO) { localUser.ensureLocalUser() }
        edits = LocalUserEdits(localUser, preferences, LocalUserWriteQueue(ioScope))
    }

    private fun shutDown() {
        runBlocking { ioScope.coroutineContext[Job]?.cancelAndJoin() }
        database.close()
    }

    private companion object {
        val CREATED_AT: Instant = Instant.parse("2026-12-15T08:00:00Z")
        const val WAIT_MILLIS = 10_000L
    }
}
