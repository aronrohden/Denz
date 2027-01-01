package dk.rohden.denz.data.timer

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dk.rohden.denz.di.DeviceState
import dk.rohden.denz.domain.timer.RestLimits
import dk.rohden.denz.domain.timer.RestTimer
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** The running rest on this device, so that it outlives the process. It never syncs. */
@Singleton
class RestTimerStore
    @Inject
    constructor(
        @DeviceState private val dataStore: DataStore<Preferences>,
    ) {
        /**
         * The stored rest if it still runs at [now] or ended so lately that its end can still be told. One that was
         * signalled, cannot be read or is longer than a rest can be counts as none.
         */
        suspend fun load(now: Instant): RestTimer? {
            val text =
                try {
                    dataStore.data.first()[KEY]
                } catch (_: IOException) {
                    null
                }
            return text?.let(::decode)?.takeIf { it.countsAt(now) }
        }

        /** A write that fails is dropped: the rest then ends with the process. */
        suspend fun save(timer: RestTimer?) {
            try {
                dataStore.edit { preferences ->
                    if (timer == null) preferences.remove(KEY) else preferences[KEY] = encode(timer)
                }
            } catch (_: IOException) {
                return
            }
        }

        private fun encode(timer: RestTimer): String =
            Json.encodeToString(
                StoredRestTimer(
                    id = timer.id,
                    workoutId = timer.workoutId,
                    setId = timer.setId,
                    startedAtMillis = timer.startedAt.toEpochMilli(),
                    endsAtMillis = timer.endsAt.toEpochMilli(),
                    lengthSeconds = timer.lengthSeconds,
                    alerted = timer.alerted,
                ),
            )

        private fun decode(text: String): RestTimer? =
            try {
                val stored = Json.decodeFromString<StoredRestTimer>(text)
                RestTimer(
                    id = stored.id,
                    workoutId = stored.workoutId,
                    setId = stored.setId,
                    startedAt = Instant.ofEpochMilli(stored.startedAtMillis),
                    endsAt = Instant.ofEpochMilli(stored.endsAtMillis),
                    lengthSeconds = stored.lengthSeconds,
                    alerted = stored.alerted,
                )
            } catch (_: SerializationException) {
                null
            }

        private fun RestTimer.countsAt(now: Instant): Boolean =
            !alerted &&
                lengthSeconds in 1..RestLimits.MAX_SECONDS &&
                endsAt <= now + Duration.ofSeconds(RestLimits.MAX_SECONDS.toLong()) &&
                endsAt >= now - Duration.ofSeconds(RestLimits.LATEST_NOTICE_SECONDS.toLong())

        @Serializable
        private data class StoredRestTimer(
            val id: String,
            val workoutId: String,
            val setId: String,
            val startedAtMillis: Long,
            val endsAtMillis: Long,
            val lengthSeconds: Int,
            val alerted: Boolean,
        )

        internal companion object {
            val KEY = stringPreferencesKey("rest_timer")
        }
    }
