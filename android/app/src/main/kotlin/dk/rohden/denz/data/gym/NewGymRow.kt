package dk.rohden.denz.data.gym

import dk.rohden.denz.data.sync.newSyncedMetadata
import java.time.Instant

internal fun newGym(
    id: String,
    name: String,
    now: Instant,
    changedAt: Instant = now,
    everythingAvailable: Boolean = true,
    platesUnlimited: Boolean = true,
    defaultKey: String? = null,
): GymEntity {
    val metadata = newSyncedMetadata(id, now)
    return GymEntity(
        id = metadata.id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = metadata.deletedAt,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
        name = name,
        nameChangedAt = changedAt,
        everythingAvailable = everythingAvailable,
        everythingAvailableChangedAt = changedAt,
        platesUnlimited = platesUnlimited,
        platesUnlimitedChangedAt = changedAt,
        defaultKey = defaultKey,
        defaultKeyChangedAt = changedAt,
    )
}
