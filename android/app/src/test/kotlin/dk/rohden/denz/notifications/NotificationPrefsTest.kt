package dk.rohden.denz.notifications

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.testing.HookedDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

// DataStore replaces its file, which only works on Windows with an Android version to pick the way by.
@RunWith(RobolectricTestRunner::class)
class NotificationPrefsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val file by lazy { File(folder.root, "device_preferences.preferences_pb") }
    private var dataStore = open()
    private var prefs = NotificationPrefs(dataStore)

    private fun open() = HookedDataStore(PreferenceDataStoreFactory.create(scope = scope) { file })

    private fun restart() {
        close()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        dataStore = open()
        prefs = NotificationPrefs(dataStore)
    }

    @After
    fun close() = runBlocking { checkNotNull(scope.coroutineContext[Job]).cancelAndJoin() }

    private fun stored() = runBlocking { prefs.observe().first() }

    @Test
    fun aNewInstallIsGentleAtFiveWithThePinnedCardAndCooldownOn() {
        val settings = stored()

        assertThat(settings.style).isEqualTo(ReminderStyle.GENTLE)
        assertThat(settings.reminderMinutes).isEqualTo(17 * 60)
        assertThat(NotificationCategory.entries.filter(settings::isOn)).containsExactlyInAnyOrder(
            NotificationCategory.WORKOUT_REMINDERS,
            NotificationCategory.PINNED_SESSION,
            NotificationCategory.COOLDOWN_FINISHED,
        )
    }

    @Test
    fun choicesSurviveARestart() {
        runBlocking {
            prefs.setSwitchedOn(NotificationCategory.MISSED_SESSIONS, true)
            prefs.setReminderStyle(ReminderStyle.ON_SCHEDULE)
            prefs.setReminderMinutes(450)
        }

        restart()

        assertThat(stored().isOn(NotificationCategory.MISSED_SESSIONS)).isTrue()
        assertThat(stored().style).isEqualTo(ReminderStyle.ON_SCHEDULE)
        assertThat(stored().reminderMinutes).isEqualTo(450)
    }

    @Test
    fun anUnknownStyleAndATimeOutsideTheDayAreReadAsTheDefaults() {
        runBlocking {
            dataStore.edit {
                it[stringPreferencesKey("notif_reminder_style")] = "loud"
                it[intPreferencesKey("notif_reminder_minutes")] = 24 * 60
            }
        }

        assertThat(stored().style).isEqualTo(ReminderStyle.GENTLE)
        assertThat(stored().reminderMinutes).isEqualTo(17 * 60)
    }

    @Test
    fun theReminderTimeIsUsedByGentleMissedSessionsAndPinBeforeStartOnly() {
        val unused = NotificationSettings(style = ReminderStyle.ON_SCHEDULE)

        assertThat(unused.usesReminderTime).isFalse()
        assertThat(NotificationSettings().usesReminderTime).isTrue()
        assertThat(unused.switched(NotificationCategory.MISSED_SESSIONS, true).usesReminderTime).isTrue()
        assertThat(unused.switched(NotificationCategory.PIN_BEFORE_START, true).usesReminderTime).isTrue()
    }
}
