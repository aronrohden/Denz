package dk.rohden.denz.data.device

import android.app.UiModeManager
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class DevicePreferencesRepositoryTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun missingDevicePreferenceKeysUseTheirDefaults() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val dataStore =
                PreferenceDataStoreFactory.create(scope = scope) {
                    temporaryFolder.newFile("device.preferences_pb")
                }

            try {
                assertThat(DevicePreferencesRepository(dataStore).observe().first())
                    .isEqualTo(DevicePreferences())
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun unknownStoredThemeUsesSystemDefault() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val dataStore =
                PreferenceDataStoreFactory.create(scope = scope) {
                    temporaryFolder.newFile("device.preferences_pb")
                }
            try {
                dataStore.edit { it[stringPreferencesKey("theme")] = "sepia" }

                assertThat(DevicePreferencesRepository(dataStore).observe().first())
                    .isEqualTo(DevicePreferences())
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun unknownCalendarViewUsesMonthDefault() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val dataStore =
                PreferenceDataStoreFactory.create(scope = scope) {
                    temporaryFolder.newFile("unknown_calendar_view.preferences_pb")
                }
            try {
                dataStore.edit { it[stringPreferencesKey("calendar_view")] = "week" }

                assertThat(DevicePreferencesRepository(dataStore).observe().first().calendarView)
                    .isEqualTo(CalendarViewPreference.MONTH)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun unreadableDevicePreferencesUseDefaultsForThemeAndWelcomeCard() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val fileBlocker = temporaryFolder.newFile("not_a_directory")
            val dataStore =
                PreferenceDataStoreFactory.create(scope = scope) {
                    File(fileBlocker, "device.preferences_pb")
                }
            try {
                assertThat(DevicePreferencesRepository(dataStore).observe().first())
                    .isEqualTo(DevicePreferences())
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun wrongTypedStoredDevicePreferencesUseDefaultsWithoutRewritingTheFile() =
        runBlocking {
            val file = temporaryFolder.newFile("wrong_types.preferences_pb")
            val wrongTheme = intPreferencesKey("theme")
            val wrongHandled = stringPreferencesKey("welcome_card_handled")
            val writer = SupervisorJob()
            try {
                val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + writer)) { file }
                store.edit {
                    it[wrongTheme] = 42
                    it[wrongHandled] = "true"
                }
            } finally {
                writer.cancelAndJoin()
            }

            val reader = SupervisorJob()
            try {
                val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + reader)) { file }

                assertThat(DevicePreferencesRepository(store).observe().first()).isEqualTo(DevicePreferences())
                val persisted = store.data.first()
                assertThat(persisted[wrongTheme]).isEqualTo(42)
                assertThat(persisted[wrongHandled]).isEqualTo("true")
            } finally {
                reader.cancelAndJoin()
            }
        }

    @Test
    fun selectedThemeAndWelcomeCardStateSurviveStoreReopenAndThemeIsAppliedAtStartup() =
        runBlocking {
            val file = temporaryFolder.newFile("device.preferences_pb")
            // Keep both stores on the test's event loop so the writer's completion callback
            // releases the file before the reader can access it.
            val writer = SupervisorJob()
            try {
                val firstScope = CoroutineScope(coroutineContext + writer)
                val firstStore = PreferenceDataStoreFactory.create(scope = firstScope) { file }
                DevicePreferencesRepository(firstStore).setTheme(ThemePreference.DARK)
                DevicePreferencesRepository(firstStore).setWelcomeCardHandled(true)
            } finally {
                withContext(NonCancellable) { writer.cancelAndJoin() }
            }

            val reader = SupervisorJob()
            val startup = SupervisorJob()
            try {
                val reopenedScope = CoroutineScope(coroutineContext + reader)
                val reopenedStore = PreferenceDataStoreFactory.create(scope = reopenedScope) { file }
                val reopenedRepository = DevicePreferencesRepository(reopenedStore)
                val appliedModes = mutableListOf<Int>()
                val themeApplier =
                    ThemeApplier(
                        reopenedRepository,
                        CoroutineScope(startup + Dispatchers.Unconfined),
                        setApplicationNightMode = { appliedModes += it },
                    )
                assertThat(reopenedRepository.observe().first())
                    .isEqualTo(DevicePreferences(ThemePreference.DARK, true))
                themeApplier.start()

                assertThat(themeApplier.appliedTheme.filterNotNull().first()).isEqualTo(ThemePreference.DARK)
                assertThat(appliedModes).isEqualTo(listOf(UiModeManager.MODE_NIGHT_YES))
            } finally {
                withContext(NonCancellable) {
                    startup.cancelAndJoin()
                    reader.cancelAndJoin()
                }
            }
        }

    @Test
    fun selectedCalendarViewSurvivesStoreReopen() =
        runBlocking {
            val file = temporaryFolder.newFile("calendar_view.preferences_pb")
            val writer = SupervisorJob()
            try {
                val firstStore =
                    PreferenceDataStoreFactory.create(
                        scope = CoroutineScope(coroutineContext + writer),
                    ) { file }
                DevicePreferencesRepository(firstStore).setCalendarView(CalendarViewPreference.LIST)
            } finally {
                withContext(NonCancellable) { writer.cancelAndJoin() }
            }

            val reader = SupervisorJob()
            try {
                val reopenedStore =
                    PreferenceDataStoreFactory.create(
                        scope = CoroutineScope(coroutineContext + reader),
                    ) { file }

                assertThat(DevicePreferencesRepository(reopenedStore).observe().first().calendarView)
                    .isEqualTo(CalendarViewPreference.LIST)
            } finally {
                withContext(NonCancellable) { reader.cancelAndJoin() }
            }
        }
}
