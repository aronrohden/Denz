package dk.rohden.denz.notifications.reminders

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import dk.rohden.denz.di.DeviceState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private const val KEPT_DAYS = 14
private const val KEPT_KEYS = 200

/** What this device has already told, by epoch day. Keys are session routes. */
@Serializable
data class ReminderLedger(
    /** The workout reminders posted on a day. */
    val posts: Map<Long, Int> = emptyMap(),
    /** The last day a session had, or needs no, reminder. */
    val reminded: Map<String, Long> = emptyMap(),
    /** The missed sessions ever named, with the last day each was still missed. */
    val missedNotified: Map<String, Long> = emptyMap(),
    val missedPostDay: Long? = null,
    val pinDismissed: Map<String, Long> = emptyMap(),
    /** The sessions the shown notifications name. */
    val reminderShown: Set<String> = emptySet(),
    val missedShown: Set<String> = emptySet(),
) {
    fun reminderPosted(
        day: Long,
        keys: Set<String>,
    ): ReminderLedger =
        copy(
            posts = posts + (day to (posts[day] ?: 0) + 1),
            reminded = reminded + keys.associateWith { day },
            reminderShown = keys,
        )

    fun reminded(
        day: Long,
        keys: Set<String>,
    ): ReminderLedger = copy(reminded = reminded + keys.associateWith { day })

    fun missedPosted(
        day: Long,
        keys: Set<String>,
    ): ReminderLedger =
        copy(
            missedNotified = missedNotified + keys.associateWith { day },
            missedPostDay = day,
            missedShown = keys,
        )

    /** Keeps the memory of the sessions that are still missed, so that none is ever named again. */
    fun stillMissed(
        day: Long,
        keys: Set<String>,
    ): ReminderLedger =
        copy(missedNotified = missedNotified + missedNotified.keys.filter(keys::contains).associateWith { day })

    fun pinDismissed(
        day: Long,
        key: String,
    ): ReminderLedger = copy(pinDismissed = pinDismissed + (key to day))

    fun pruned(today: Long): ReminderLedger {
        val oldest = today - KEPT_DAYS

        fun Map<String, Long>.recent() =
            entries
                .filter { it.value >= oldest }
                .sortedByDescending { it.value }
                .take(KEPT_KEYS)
                .associate { it.toPair() }
        return copy(
            posts = posts.filterKeys { it >= oldest },
            reminded = reminded.recent(),
            missedNotified = missedNotified.recent(),
            pinDismissed = pinDismissed.recent(),
        )
    }
}

@Singleton
class ReminderLedgerStore
    @Inject
    constructor(
        @DeviceState private val dataStore: DataStore<Preferences>,
    ) {
        /** A ledger that cannot be read counts as empty. */
        val ledger: Flow<ReminderLedger> =
            dataStore.data
                .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
                .map { decode(it[KEY]) }
                .distinctUntilChanged()

        /** A write that fails is dropped: what it would have recorded can then be told once more. */
        suspend fun update(change: (ReminderLedger) -> ReminderLedger) {
            try {
                dataStore.edit { it[KEY] = Json.encodeToString(change(decode(it[KEY]))) }
            } catch (_: IOException) {
                return
            }
        }

        private fun decode(text: String?): ReminderLedger =
            try {
                text?.let { Json.decodeFromString<ReminderLedger>(it) } ?: ReminderLedger()
            } catch (_: SerializationException) {
                ReminderLedger()
            }

        internal companion object {
            val KEY = stringPreferencesKey("reminder_ledger")
        }
    }
