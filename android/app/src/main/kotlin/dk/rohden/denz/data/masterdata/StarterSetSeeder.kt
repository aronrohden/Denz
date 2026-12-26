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

            database.withTransaction { addMissingItems(clock.instant()) }
            dataStore.edit { it[VERSION_KEY] = starterSet.version }
        }

        private suspend fun addMissingItems(now: Instant) {
            val muscleGroups = database.muscleGroupDao()
            muscleGroups.insert(
                missing("muscle_group", starterSet.muscleGroups, muscleGroups::findIdsIncludingDeleted)
                    .map { (id, item) -> muscleGroup(id, item, now) },
            )
            val equipment = database.equipmentDao()
            equipment.insert(
                missing("equipment", starterSet.equipment, equipment::findIdsIncludingDeleted)
                    .map { (id, item) -> equipment(id, item, now) },
            )
            val variations = database.variationDao()
            variations.insert(
                missing("variation", starterSet.variations, variations::findIdsIncludingDeleted)
                    .map { (id, item) -> variation(id, item, now) },
            )
        }

        private suspend fun <T : StarterItem> missing(
            table: String,
            items: List<T>,
            storedIds: suspend (List<String>) -> List<String>,
        ): Map<String, T> {
            val byId = items.associateBy { DefaultIds.of(table, it.defaultKey) }
            return byId - storedIds(byId.keys.toList()).toSet()
        }

        private fun muscleGroup(
            id: String,
            item: StarterMuscleGroup,
            now: Instant,
        ) = MuscleGroupEntity(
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

        private fun equipment(
            id: String,
            item: StarterEquipment,
            now: Instant,
        ) = EquipmentEntity(
            id = id,
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
            localRevision = 1,
            name = context.getString(item.name),
            nameChangedAt = Instant.EPOCH,
            defaultConvention = item.convention.code,
            defaultConventionChangedAt = Instant.EPOCH,
            defaultIncrementKg = item.incrementKg,
            defaultIncrementKgChangedAt = Instant.EPOCH,
            showInName = item.showInName,
            showInNameChangedAt = Instant.EPOCH,
            archived = false,
            archivedChangedAt = Instant.EPOCH,
            defaultKey = item.defaultKey,
            defaultKeyChangedAt = Instant.EPOCH,
        )

        private fun variation(
            id: String,
            item: StarterVariation,
            now: Instant,
        ) = VariationEntity(
            id = id,
            createdAt = now,
            updatedAt = now,
            deletedAt = null,
            localRevision = 1,
            name = context.getString(item.name),
            nameChangedAt = Instant.EPOCH,
            archived = false,
            archivedChangedAt = Instant.EPOCH,
            defaultKey = item.defaultKey,
            defaultKeyChangedAt = Instant.EPOCH,
        )

        internal companion object {
            val VERSION_KEY = intPreferencesKey("starter_set_version")
        }
    }
