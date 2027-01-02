package dk.rohden.denz.data.progress

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import dk.rohden.denz.di.DeviceState
import dk.rohden.denz.domain.progress.MilestoneKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject

/** The places on its ladder of the highest milestone celebrated and dismissed on this device. */
data class MilestoneMark(
    val celebrated: Int,
    val dismissed: Int,
) {
    val isCelebrating: Boolean get() = celebrated > dismissed
}

/** What is remembered of the milestones. It never leaves the device, and a total that drops never lowers it. */
class MilestoneStore
    @Inject
    constructor(
        @DeviceState private val dataStore: DataStore<Preferences>,
    ) {
        /** Without a kind that was never recorded. */
        fun observe(): Flow<Map<MilestoneKind, MilestoneMark>> =
            dataStore.data
                .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
                .map { preferences ->
                    MilestoneKind.entries
                        .mapNotNull { kind ->
                            val celebrated = preferences[celebratedKey(kind)] ?: return@mapNotNull null
                            kind to MilestoneMark(celebrated, preferences[dismissedKey(kind)] ?: celebrated)
                        }.toMap()
                }.distinctUntilChanged()

        /** The first record of a kind is silent: what was passed before it is not celebrated. */
        suspend fun record(reached: Map<MilestoneKind, Int>) =
            write { preferences ->
                reached.forEach { (kind, index) ->
                    val celebrated = preferences[celebratedKey(kind)]
                    if (celebrated == null) {
                        preferences[celebratedKey(kind)] = index
                        preferences[dismissedKey(kind)] = index
                    } else if (index > celebrated) {
                        preferences[celebratedKey(kind)] = index
                    }
                }
            }

        suspend fun dismiss(
            kind: MilestoneKind,
            index: Int,
        ) = write { it[dismissedKey(kind)] = index }

        // A failed write leaves the card as it is, to be dismissed again.
        private suspend fun write(change: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
            try {
                dataStore.edit { change(it) }
            } catch (_: IOException) {
                return
            }
        }

        private fun celebratedKey(kind: MilestoneKind) =
            intPreferencesKey("progress_milestone_${kind.name.lowercase()}_celebrated")

        private fun dismissedKey(kind: MilestoneKind) =
            intPreferencesKey("progress_milestone_${kind.name.lowercase()}_dismissed")
    }
