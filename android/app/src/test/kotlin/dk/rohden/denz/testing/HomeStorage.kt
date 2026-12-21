package dk.rohden.denz.testing

import android.content.Context
import android.os.LocaleList
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.home.ui.HomeViewModel
import dk.rohden.denz.home.ui.RepositoryHomeStores
import dk.rohden.denz.profile.ui.ProfileViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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

    init {
        LocaleList.setDefault(LocaleList(Locale.forLanguageTag("da-DK")))
        open()
    }

    val scope: CoroutineScope get() = ioScope

    fun viewModel(initialUnits: UnitDefaults): HomeViewModel =
        HomeViewModel(
            stores = RepositoryHomeStores(localUser, preferences, device),
            applicationScope = ioScope,
            initialUnits = initialUnits,
            observationScope = ioScope,
        )

    fun profileViewModel(): ProfileViewModel = ProfileViewModel(localUser, ioScope)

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
        runBlocking(Dispatchers.IO) { localUser.ensureLocalUser() }
    }

    private fun shutDown() {
        ioScope.cancel()
        database.close()
    }

    private companion object {
        val CREATED_AT: Instant = Instant.parse("2026-12-15T08:00:00Z")
    }
}
