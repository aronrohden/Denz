package dk.rohden.denz.data.masterdata

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.room.withTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.domain.exercise.DEFAULT_RECOVERY_HOURS
import dk.rohden.denz.domain.exercise.recoverySeconds
import kotlinx.coroutines.flow.first
import java.io.IOException
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

/**
 * Adds the starter items that are missing, once per starter set version. An item with its id, deleted or edited, is
 * left as it is, and a seeded item has change time 0 in every field, so that any chosen value wins over it.
 */
class StarterSetSeeder
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val starterSet: StarterSet,
        private val database: DenzDatabase,
        private val dataStore: DataStore<Preferences>,
        private val queue: LocalUserWriteQueue,
        private val clock: Clock,
    ) {
        /** Seeds in the background, in turn with the other writes. */
        fun start() =
            queue.enqueue {
                try {
                    seed()
                } catch (_: IOException) {
                    // The marker could not be read or stored; the next start tries again.
                }
            }

        internal suspend fun seed() {
            if ((dataStore.data.first()[VERSION_KEY] ?: 0) >= starterSet.version) return

            database.withTransaction { addMissingMuscleGroups() }
            dataStore.edit { it[VERSION_KEY] = starterSet.version }
        }

        private suspend fun addMissingMuscleGroups() {
            val dao = database.muscleGroupDao()
            val items = starterSet.muscleGroups.associateBy { DefaultIds.of("muscle_group", it.defaultKey) }
            val missing = items - dao.findIdsIncludingDeleted(items.keys.toList()).toSet()
            val now = clock.instant()
            dao.insert(
                missing.map { (id, item) ->
                    MuscleGroupEntity(
                        id = id,
                        createdAt = now,
                        updatedAt = now,
                        deletedAt = null,
                        localRevision = 1,
                        name = context.getString(item.name),
                        nameChangedAt = Instant.EPOCH,
                        recoverySeconds = recoverySeconds(DEFAULT_RECOVERY_HOURS),
                        recoverySecondsChangedAt = Instant.EPOCH,
                        archived = false,
                        archivedChangedAt = Instant.EPOCH,
                        defaultKey = item.defaultKey,
                        defaultKeyChangedAt = Instant.EPOCH,
                    )
                },
            )
        }

        internal companion object {
            val VERSION_KEY = intPreferencesKey("starter_set_version")
        }
    }
