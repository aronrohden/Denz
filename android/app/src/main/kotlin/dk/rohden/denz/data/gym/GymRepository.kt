package dk.rohden.denz.data.gym

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.enqueueTransaction
import dk.rohden.denz.data.masterdata.metadata
import dk.rohden.denz.data.sync.SyncedMetadata
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.data.sync.deleteRecord
import dk.rohden.denz.data.sync.restoreRecord
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.ignoringCase
import dk.rohden.denz.domain.gym.BODYWEIGHT_KEY
import dk.rohden.denz.domain.gym.DefaultGym
import dk.rohden.denz.domain.gym.DefaultGymResolver
import dk.rohden.denz.domain.gym.GymCandidate
import dk.rohden.denz.domain.gym.validateGymName
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

/** A live gym with what a list says about it. */
data class GymOverview(
    val id: String,
    val name: String,
    val isDefault: Boolean,
    val everythingAvailable: Boolean,
    /** The available equipment types besides Bodyweight. Says nothing when everything is available. */
    val availableTypes: Int,
)

/** A gym that was deleted, with the rows that went with it. */
data class DeletedGym(
    val id: String,
    val name: String,
    val equipmentRowIds: List<String>,
    val plateRowIds: List<String>,
)

fun interface GymOverviewSource {
    /** Every gym that is not deleted, in no particular order. */
    fun observe(): Flow<List<GymOverview>>
}

/** Writes are queued, so they are finished also when the screen that made them is gone. */
interface GymEditing {
    /**
     * Renames the gym [id], or adds it with everything available when there is none yet. An invalid name is not stored,
     * and a deleted gym stays deleted.
     */
    fun saveName(
        id: String,
        name: String,
    )

    fun setDefault(id: String)

    /** Null when the gym stays because it is the default, and when there is no such gym. */
    suspend fun delete(id: String): DeletedGym?

    /** Undoes [delete]. False, with everything left deleted, when another gym has taken the name meanwhile. */
    suspend fun restore(deleted: DeletedGym): Boolean
}

class GymRepository
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val preferences: UserPreferencesRepository,
        private val queue: LocalUserWriteQueue,
        private val clock: Clock,
    ) : GymOverviewSource,
        GymEditing {
        override fun observe(): Flow<List<GymOverview>> =
            combine(
                database.gymDao().observeLive(),
                database.gymInventoryDao().observeAvailableEquipment(),
                database.equipmentDao().observeLive(),
                preferences.observe(),
            ) { gyms, rows, types, stored ->
                val default = defaultOf(gyms, stored?.defaultGymId)
                val counted = types.filter { it.defaultKey != BODYWEIGHT_KEY }.map { it.id }.toSet()
                val typesByGym = rows.filter { it.equipmentId in counted }.groupingBy { it.gymId }.eachCount()
                gyms.map {
                    GymOverview(
                        id = it.id,
                        name = it.name,
                        isDefault = default == DefaultGym.Stored(it.id),
                        everythingAvailable = it.everythingAvailable,
                        availableTypes = typesByGym[it.id] ?: 0,
                    )
                }
            }

        override fun saveName(
            id: String,
            name: String,
        ) = write {
            val dao = database.gymDao()
            val others = dao.findLive().filter { it.id != id }.map { it.name }
            val valid = validateGymName(name, others) as? NameResult.Valid ?: return@write
            val stored = dao.findByIdIncludingDeleted(id)
            when {
                stored == null -> {
                    dao.insert(listOf(newGym(id, valid.name, clock.instant())))
                }

                stored.deletedAt == null -> {
                    val change =
                        changeField(stored.metadata(), stored.name, valid.name, stored.nameChangedAt, clock.instant())
                            ?: return@write
                    dao.update(
                        stored.copy(
                            name = valid.name,
                            nameChangedAt = change.changedAt,
                            updatedAt = change.metadata.updatedAt,
                            localRevision = change.metadata.localRevision,
                        ),
                    )
                }
            }
        }

        override fun setDefault(id: String) =
            write {
                val gym = database.gymDao().findByIdIncludingDeleted(id)
                if (gym == null || gym.deletedAt != null) return@write
                preferences.setDefaultGymId(id)
            }

        // Deciding and deleting in one transaction, so that a gym that became the default meanwhile stays.
        override suspend fun delete(id: String): DeletedGym? =
            queue.submit {
                database.withTransaction {
                    val gyms = database.gymDao().findLive()
                    val chosenId = database.userPreferencesDao().findLive()?.defaultGymId
                    val gym = gyms.firstOrNull { it.id == id }
                    if (gym == null || defaultOf(gyms, chosenId) == DefaultGym.Stored(id)) {
                        null
                    } else {
                        database.tombstoneGym(gym, clock.instant())
                    }
                }
            }

        // Checking the name and restoring in one transaction, so that no two live gyms get the same name.
        override suspend fun restore(deleted: DeletedGym): Boolean =
            queue.submit {
                database.withTransaction {
                    val gym = database.gymDao().findByIdIncludingDeleted(deleted.id)
                    if (gym?.deletedAt != null && isNameTaken(gym)) return@withTransaction false
                    val now = clock.instant()
                    gym?.let { database.gymDao().update(it.withMetadata(restoreRecord(it.metadata(), now))) }
                    val equipment =
                        database.gymInventoryDao().findEquipmentIncludingDeleted(deleted.equipmentRowIds)
                    database.gymInventoryDao().updateEquipment(
                        equipment.map { it.withMetadata(restoreRecord(it.metadata(), now)) },
                    )
                    val plates = database.gymInventoryDao().findPlatesIncludingDeleted(deleted.plateRowIds)
                    database.gymInventoryDao().updatePlates(
                        plates.map { it.withMetadata(restoreRecord(it.metadata(), now)) },
                    )
                    true
                }
            }

        private suspend fun isNameTaken(gym: GymEntity): Boolean {
            val name = gym.name.trim().ignoringCase()
            return database.gymDao().findLive().any { it.id != gym.id && it.name.trim().ignoringCase() == name }
        }

        private fun write(block: suspend () -> Unit) = queue.enqueueTransaction(database, block)
    }

/** Deletes [gym] with its rows. For a caller that is in a transaction. */
internal suspend fun DenzDatabase.tombstoneGym(
    gym: GymEntity,
    now: Instant,
): DeletedGym {
    val equipment = gymInventoryDao().findLiveEquipment(gym.id)
    val plates = gymInventoryDao().findLivePlates(gym.id)
    gymDao().update(gym.withMetadata(deleteRecord(gym.metadata(), now)))
    gymInventoryDao().updateEquipment(equipment.map { it.withMetadata(deleteRecord(it.metadata(), now)) })
    gymInventoryDao().updatePlates(plates.map { it.withMetadata(deleteRecord(it.metadata(), now)) })
    return DeletedGym(gym.id, gym.name, equipment.map { it.id }, plates.map { it.id })
}

internal fun defaultOf(
    gyms: List<GymEntity>,
    chosenId: String?,
): DefaultGym = DefaultGymResolver.resolve(gyms.map { GymCandidate(it.id, it.createdAt) }, chosenId)

private fun GymEntity.withMetadata(metadata: SyncedMetadata) =
    copy(deletedAt = metadata.deletedAt, updatedAt = metadata.updatedAt, localRevision = metadata.localRevision)

private fun GymEquipmentEntity.withMetadata(metadata: SyncedMetadata) =
    copy(deletedAt = metadata.deletedAt, updatedAt = metadata.updatedAt, localRevision = metadata.localRevision)

private fun GymPlateEntity.withMetadata(metadata: SyncedMetadata) =
    copy(deletedAt = metadata.deletedAt, updatedAt = metadata.updatedAt, localRevision = metadata.localRevision)
