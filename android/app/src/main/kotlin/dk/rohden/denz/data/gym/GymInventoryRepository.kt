package dk.rohden.denz.data.gym

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.EquipmentEntity
import dk.rohden.denz.data.masterdata.enqueueTransaction
import dk.rohden.denz.data.masterdata.metadata
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.data.sync.FieldChange
import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.gym.BODYWEIGHT_KEY
import dk.rohden.denz.domain.gym.MAX_PLATE_WEIGHTS
import dk.rohden.denz.domain.gym.PLATE_PAIRS
import dk.rohden.denz.domain.gym.Plate
import dk.rohden.denz.domain.gym.WeightRange
import dk.rohden.denz.domain.gym.isValidPlateWeightKg
import dk.rohden.denz.domain.gym.plateGrams
import dk.rohden.denz.domain.gym.presentPlates
import dk.rohden.denz.domain.gym.validBarWeightKg
import dk.rohden.denz.domain.gym.validRange
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

/** An equipment type as one gym has it. Stored values that break the rules are absent. */
data class GymEquipment(
    val equipmentId: String,
    val name: String,
    val convention: WeightConvention,
    val defaultIncrementKg: Double?,
    val defaultKey: String?,
    val available: Boolean,
    val range: WeightRange?,
    val barWeightKg: Double?,
)

/** What a configured gym has. It is kept also while the gym has everything available. */
data class GymInventory(
    val everythingAvailable: Boolean,
    val platesUnlimited: Boolean,
    /** Every type the gym can be asked about: not Bodyweight, and archived ones only while available. */
    val equipment: List<GymEquipment>,
    /** The plate set, heaviest first. */
    val plates: List<Plate>,
)

fun interface GymInventorySource {
    /** Null when there is no such gym. */
    fun observe(gymId: String): Flow<GymInventory?>
}

/** Writes are queued. They do nothing for a gym that is deleted or not there. */
interface GymInventoryEditing {
    /** The first time it is switched off, every type that is not archived becomes available. */
    fun setEverythingAvailable(
        gymId: String,
        everythingAvailable: Boolean,
    )

    fun setAvailable(
        gymId: String,
        equipmentId: String,
        available: Boolean,
    )

    fun setRange(
        gymId: String,
        equipmentId: String,
        range: WeightRange?,
    )

    fun setBarWeight(
        gymId: String,
        equipmentId: String,
        kilograms: Double?,
    )

    fun setPlatesUnlimited(
        gymId: String,
        unlimited: Boolean,
    )

    /** Adds, changes or, with 0 pairs, removes the plate of this weight. */
    fun setPlatePairs(
        gymId: String,
        weightKg: Double,
        pairs: Int,
    )
}

class GymInventoryRepository
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val queue: LocalUserWriteQueue,
        private val clock: Clock,
    ) : GymInventorySource,
        GymInventoryEditing {
        override fun observe(gymId: String): Flow<GymInventory?> =
            combine(
                database.gymDao().observeLive(),
                database.equipmentDao().observeLive(),
                database.gymInventoryDao().observeLiveEquipment(gymId),
                database.gymInventoryDao().observeLivePlates(gymId),
            ) { gyms, types, rows, plates ->
                gyms.firstOrNull { it.id == gymId }?.let { gym ->
                    GymInventory(
                        everythingAvailable = gym.everythingAvailable,
                        platesUnlimited = gym.platesUnlimited,
                        equipment = equipmentAt(types, rows),
                        plates = presentPlates(plates.map { it.toPlate() }),
                    )
                }
            }

        override fun setEverythingAvailable(
            gymId: String,
            everythingAvailable: Boolean,
        ) = edit(gymId) { gym, now ->
            gym
                .change(gym.everythingAvailable, everythingAvailable, gym.everythingAvailableChangedAt, now)
                ?.let {
                    database.gymDao().update(
                        gym.copy(
                            everythingAvailable = everythingAvailable,
                            everythingAvailableChangedAt = it.changedAt,
                            updatedAt = it.metadata.updatedAt,
                            localRevision = it.metadata.localRevision,
                        ),
                    )
                }
            val dao = database.gymInventoryDao()
            if (!everythingAvailable && dao.findLiveEquipment(gymId).isEmpty()) {
                val rows =
                    database
                        .equipmentDao()
                        .findLive()
                        .filterNot { it.archived }
                        .map { newGymEquipment(gymId, it.id, available = true, now) }
                // A deleted row keeps its id, and a derived row is never revived.
                val taken = dao.findEquipmentIncludingDeleted(rows.map { it.id }).map { it.id }.toSet()
                dao.insertEquipment(rows.filterNot { it.id in taken })
            }
        }

        override fun setAvailable(
            gymId: String,
            equipmentId: String,
            available: Boolean,
        ) = edit(gymId) { _, now ->
            val dao = database.gymInventoryDao()
            val stored = findEquipment(gymId, equipmentId)
            if (stored == null) {
                dao.insertEquipment(listOf(newGymEquipment(gymId, equipmentId, available, now)))
            } else if (stored.deletedAt == null) {
                dao.updateEquipment(listOf(stored.withAvailable(available, now)))
            }
        }

        override fun setRange(
            gymId: String,
            equipmentId: String,
            range: WeightRange?,
        ) {
            require(range == null || validRange(range.fromKg, range.toKg, range.stepKg) != null)
            changeDetail(gymId, equipmentId) { row, now -> row.withRange(range, now) }
        }

        override fun setBarWeight(
            gymId: String,
            equipmentId: String,
            kilograms: Double?,
        ) {
            require(kilograms == null || validBarWeightKg(kilograms) != null)
            changeDetail(gymId, equipmentId) { row, now -> row.withBarWeight(kilograms, now) }
        }

        override fun setPlatesUnlimited(
            gymId: String,
            unlimited: Boolean,
        ) = edit(gymId) { gym, now ->
            gym.change(gym.platesUnlimited, unlimited, gym.platesUnlimitedChangedAt, now)?.let {
                database.gymDao().update(
                    gym.copy(
                        platesUnlimited = unlimited,
                        platesUnlimitedChangedAt = it.changedAt,
                        updatedAt = it.metadata.updatedAt,
                        localRevision = it.metadata.localRevision,
                    ),
                )
            }
        }

        override fun setPlatePairs(
            gymId: String,
            weightKg: Double,
            pairs: Int,
        ) {
            require(isValidPlateWeightKg(weightKg) && (pairs == 0 || pairs in PLATE_PAIRS))
            edit(gymId) { _, now ->
                val dao = database.gymInventoryDao()
                val id = gymPlateId(gymId, weightKg)
                val stored = dao.findPlatesIncludingDeleted(listOf(id)).singleOrNull()
                val live = dao.findLivePlates(gymId)
                // Sync can bring a weight twice; every row of it changes, so that no other one takes its place.
                val sameWeight = live.filter { plateGrams(it.weightKg) == plateGrams(weightKg) }
                val adds = pairs > 0 && sameWeight.none { it.pairs > 0 }
                if (adds && presentPlates(live.map { it.toPlate() }).size >= MAX_PLATE_WEIGHTS) return@edit
                if (sameWeight.isNotEmpty()) {
                    dao.updatePlates(sameWeight.map { it.withPairs(pairs, now) })
                } else if (stored == null && pairs > 0) {
                    dao.insertPlates(listOf(newGymPlate(id, gymId, weightKg, pairs, now)))
                }
            }
        }

        private suspend fun findEquipment(
            gymId: String,
            equipmentId: String,
        ): GymEquipmentEntity? =
            database
                .gymInventoryDao()
                .findEquipmentIncludingDeleted(listOf(DefaultIds.derived("gym_equipment", gymId, equipmentId)))
                .singleOrNull()

        /** Only for equipment the gym has a row for, which every available one has. */
        private fun changeDetail(
            gymId: String,
            equipmentId: String,
            change: (GymEquipmentEntity, Instant) -> GymEquipmentEntity,
        ) = edit(gymId) { _, now ->
            val stored = findEquipment(gymId, equipmentId)?.takeIf { it.deletedAt == null } ?: return@edit
            database.gymInventoryDao().updateEquipment(listOf(change(stored, now)))
        }

        private fun edit(
            gymId: String,
            block: suspend (GymEntity, Instant) -> Unit,
        ) = queue.enqueueTransaction(database) {
            val gym = database.gymDao().findByIdIncludingDeleted(gymId)?.takeIf { it.deletedAt == null }
            if (gym != null) block(gym, clock.instant())
        }
    }

private fun equipmentAt(
    types: List<EquipmentEntity>,
    rows: List<GymEquipmentEntity>,
): List<GymEquipment> {
    val rowsByType = rows.associateBy { it.equipmentId }
    return types
        .filter { it.defaultKey != BODYWEIGHT_KEY }
        .mapNotNull { type ->
            val row = rowsByType[type.id]
            val available = row?.available == true
            if (type.archived && !available) return@mapNotNull null
            GymEquipment(
                equipmentId = type.id,
                name = type.name,
                convention = WeightConvention.fromCode(type.defaultConvention),
                defaultIncrementKg = type.defaultIncrementKg,
                defaultKey = type.defaultKey,
                available = available,
                range = row?.let { validRange(it.rangeFromKg, it.rangeToKg, it.rangeStepKg) },
                barWeightKg = validBarWeightKg(row?.barWeightKg),
            )
        }
}

internal fun GymPlateEntity.toPlate() = Plate(weightKg, pairs)

private fun <T> GymEntity.change(
    previous: T,
    new: T,
    changedAt: Instant,
    now: Instant,
): FieldChange? = changeField(metadata(), previous, new, changedAt, now)

private fun GymEquipmentEntity.withAvailable(
    value: Boolean,
    now: Instant,
): GymEquipmentEntity =
    changeField(metadata(), available, value, availableChangedAt, now)?.let {
        copy(
            available = value,
            availableChangedAt = it.changedAt,
            updatedAt = it.metadata.updatedAt,
            localRevision = it.metadata.localRevision,
        )
    } ?: this

// Each of the three is a field of its own, which only its own change may move in a merge.
private fun GymEquipmentEntity.withRange(
    range: WeightRange?,
    now: Instant,
): GymEquipmentEntity =
    withRangeFrom(range?.fromKg, now).withRangeTo(range?.toKg, now).withRangeStep(range?.stepKg, now)

private fun GymEquipmentEntity.withRangeFrom(
    value: Double?,
    now: Instant,
): GymEquipmentEntity =
    changeField(metadata(), rangeFromKg, value, rangeFromKgChangedAt, now)?.let {
        copy(
            rangeFromKg = value,
            rangeFromKgChangedAt = it.changedAt,
            updatedAt = it.metadata.updatedAt,
            localRevision = it.metadata.localRevision,
        )
    } ?: this

private fun GymEquipmentEntity.withRangeTo(
    value: Double?,
    now: Instant,
): GymEquipmentEntity =
    changeField(metadata(), rangeToKg, value, rangeToKgChangedAt, now)?.let {
        copy(
            rangeToKg = value,
            rangeToKgChangedAt = it.changedAt,
            updatedAt = it.metadata.updatedAt,
            localRevision = it.metadata.localRevision,
        )
    } ?: this

private fun GymEquipmentEntity.withRangeStep(
    value: Double?,
    now: Instant,
): GymEquipmentEntity =
    changeField(metadata(), rangeStepKg, value, rangeStepKgChangedAt, now)?.let {
        copy(
            rangeStepKg = value,
            rangeStepKgChangedAt = it.changedAt,
            updatedAt = it.metadata.updatedAt,
            localRevision = it.metadata.localRevision,
        )
    } ?: this

private fun GymEquipmentEntity.withBarWeight(
    value: Double?,
    now: Instant,
): GymEquipmentEntity =
    changeField(metadata(), barWeightKg, value, barWeightKgChangedAt, now)?.let {
        copy(
            barWeightKg = value,
            barWeightKgChangedAt = it.changedAt,
            updatedAt = it.metadata.updatedAt,
            localRevision = it.metadata.localRevision,
        )
    } ?: this

private fun GymPlateEntity.withPairs(
    value: Int,
    now: Instant,
): GymPlateEntity =
    changeField(metadata(), pairs, value, pairsChangedAt, now)?.let {
        copy(
            pairs = value,
            pairsChangedAt = it.changedAt,
            updatedAt = it.metadata.updatedAt,
            localRevision = it.metadata.localRevision,
        )
    } ?: this
