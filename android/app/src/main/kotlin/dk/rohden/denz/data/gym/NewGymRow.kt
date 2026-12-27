package dk.rohden.denz.data.gym

import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.data.sync.newSyncedMetadata
import dk.rohden.denz.domain.gym.plateGrams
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

internal fun newGymEquipment(
    gymId: String,
    equipmentId: String,
    available: Boolean,
    now: Instant,
): GymEquipmentEntity {
    val metadata = newSyncedMetadata(DefaultIds.derived("gym_equipment", gymId, equipmentId), now)
    return GymEquipmentEntity(
        id = metadata.id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = metadata.deletedAt,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
        gymId = gymId,
        gymIdChangedAt = now,
        equipmentId = equipmentId,
        equipmentIdChangedAt = now,
        available = available,
        availableChangedAt = now,
        rangeFromKg = null,
        rangeFromKgChangedAt = now,
        rangeToKg = null,
        rangeToKgChangedAt = now,
        rangeStepKg = null,
        rangeStepKgChangedAt = now,
        barWeightKg = null,
        barWeightKgChangedAt = now,
    )
}

/** Plates of the same weight in whole grams are the same row. */
internal fun gymPlateId(
    gymId: String,
    weightKg: Double,
): String = DefaultIds.derived("gym_plate", gymId, plateGrams(weightKg).toString())

internal fun newGymPlate(
    id: String,
    gymId: String,
    weightKg: Double,
    pairs: Int,
    now: Instant,
): GymPlateEntity {
    val metadata = newSyncedMetadata(id, now)
    return GymPlateEntity(
        id = metadata.id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = metadata.deletedAt,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
        gymId = gymId,
        gymIdChangedAt = now,
        weightKg = weightKg,
        weightKgChangedAt = now,
        pairs = pairs,
        pairsChangedAt = now,
    )
}
