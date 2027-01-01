package dk.rohden.denz.notifications.pinned

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import dk.rohden.denz.di.DeviceState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Which workout's card the user swiped away, if any. */
@Singleton
class PinnedDismissal
    @Inject
    constructor(
        @DeviceState private val dataStore: DataStore<Preferences>,
    ) {
        private val stored: Flow<String?> =
            dataStore.data
                .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
                .map { it[KEY] }

        // Known at once, so that no update can come in between the swipe and its storing.
        private val changed = MutableStateFlow<Change?>(null)

        val workoutId: Flow<String?> =
            combine(stored, changed) { stored, change -> if (change == null) stored else change.workoutId }
                .distinctUntilChanged()

        suspend fun dismiss(workoutId: String) {
            changed.value = Change(workoutId)
            write { it[KEY] = workoutId }
        }

        suspend fun clear() {
            changed.value = Change(null)
            // Called at every edit of a workout, so nothing is written while there is nothing to remove.
            if (stored.first() != null) write { it.remove(KEY) }
        }

        private suspend fun write(change: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
            try {
                dataStore.edit { change(it) }
            } catch (_: IOException) {
                return
            }
        }

        private data class Change(
            val workoutId: String?,
        )

        internal companion object {
            val KEY = stringPreferencesKey("pinned_dismissed_workout")
        }
    }
