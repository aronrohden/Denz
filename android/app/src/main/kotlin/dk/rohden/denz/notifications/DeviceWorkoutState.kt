package dk.rohden.denz.notifications

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import dk.rohden.denz.data.timer.RestTimerStore
import dk.rohden.denz.data.user.LocalFiles
import dk.rohden.denz.di.DeviceState
import dk.rohden.denz.notifications.pinned.PinnedDismissal
import dk.rohden.denz.notifications.reminders.ReminderLedgerStore
import javax.inject.Inject

/** What this device keeps about the user's workouts, removed with them. That the permission was asked for stays. */
class DeviceWorkoutState
    @Inject
    constructor(
        @DeviceState private val dataStore: DataStore<Preferences>,
        private val poster: NotificationPoster,
    ) : LocalFiles {
        override suspend fun clear() {
            // Without the ledger nothing would later withdraw what names the removed data.
            NotificationCategory.entries.forEach { poster.cancel(it) }
            dataStore.edit {
                it.remove(RestTimerStore.KEY)
                it.remove(ReminderLedgerStore.KEY)
                it.remove(PinnedDismissal.KEY)
            }
        }
    }
