package dk.rohden.denz.testing

import dk.rohden.denz.data.gym.GymEntity
import dk.rohden.denz.data.gym.GymEquipmentEntity
import dk.rohden.denz.data.gym.GymPlateEntity
import dk.rohden.denz.data.sync.DefaultIds
import java.time.Instant

/** A gym of the user's own, as the editor will store it. */
fun gymRow(
    id: String,
    name: String,
    everythingAvailable: Boolean = true,
    createdAt: Instant = MasterDataFixture.NOW,
) = GymEntity(
    id = id,
    createdAt = createdAt,
    updatedAt = createdAt,
    deletedAt = null,
    localRevision = 1,
    name = name,
    nameChangedAt = createdAt,
    everythingAvailable = everythingAvailable,
    everythingAvailableChangedAt = createdAt,
    platesUnlimited = true,
    platesUnlimitedChangedAt = createdAt,
    defaultKey = null,
    defaultKeyChangedAt = createdAt,
)

fun gymPlateRow(
    gymId: String,
    weightGrams: Int,
    pairs: Int = 2,
    createdAt: Instant = MasterDataFixture.NOW,
) = GymPlateEntity(
    id = DefaultIds.derived("gym_plate", gymId, weightGrams.toString()),
    createdAt = createdAt,
    updatedAt = createdAt,
    deletedAt = null,
    localRevision = 1,
    gymId = gymId,
    gymIdChangedAt = createdAt,
    weightKg = weightGrams / 1000.0,
    weightKgChangedAt = createdAt,
    pairs = pairs,
    pairsChangedAt = createdAt,
)

fun gymEquipmentRow(
    gymId: String,
    equipmentId: String,
    available: Boolean = true,
    createdAt: Instant = MasterDataFixture.NOW,
) = GymEquipmentEntity(
    id = DefaultIds.derived("gym_equipment", gymId, equipmentId),
    createdAt = createdAt,
    updatedAt = createdAt,
    deletedAt = null,
    localRevision = 1,
    gymId = gymId,
    gymIdChangedAt = createdAt,
    equipmentId = equipmentId,
    equipmentIdChangedAt = createdAt,
    available = available,
    availableChangedAt = createdAt,
    rangeFromKg = null,
    rangeFromKgChangedAt = createdAt,
    rangeToKg = null,
    rangeToKgChangedAt = createdAt,
    rangeStepKg = null,
    rangeStepKgChangedAt = createdAt,
    barWeightKg = null,
    barWeightKgChangedAt = createdAt,
)
