package dk.rohden.denz.data.gym

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.data.sync.newSyncedMetadata
import dk.rohden.denz.domain.portable.GymV2
import dk.rohden.denz.domain.portable.PortableFileV2
import java.time.Instant
import javax.inject.Inject

/** Gyms as units of a file. */
class GymUnitHandler
    @Inject
    constructor(
        private val database: DenzDatabase,
    ) {
        /**
         * Adds the default gyms of the bundled [file] that have no row, deleted rows included, with change time 0 in
         * every field. For a caller that is in a transaction.
         */
        suspend fun addMissingDefaults(
            file: PortableFileV2,
            now: Instant,
        ) {
            val gyms = database.gymDao()
            val byId = file.gyms.associateBy { DefaultIds.of("gym", checkNotNull(it.defaultKey)) }
            val missing = byId - gyms.findIdsIncludingDeleted(byId.keys.toList()).toSet()
            gyms.insert(missing.map { (id, item) -> newDefaultGym(id, item, now) })
        }
    }

private fun newDefaultGym(
    id: String,
    item: GymV2,
    now: Instant,
): GymEntity {
    val metadata = newSyncedMetadata(id, now)
    return GymEntity(
        id = metadata.id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = metadata.deletedAt,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
        name = item.name,
        nameChangedAt = Instant.EPOCH,
        everythingAvailable = item.everythingAvailable,
        everythingAvailableChangedAt = Instant.EPOCH,
        platesUnlimited = item.platesUnlimited,
        platesUnlimitedChangedAt = Instant.EPOCH,
        defaultKey = item.defaultKey,
        defaultKeyChangedAt = Instant.EPOCH,
    )
}
