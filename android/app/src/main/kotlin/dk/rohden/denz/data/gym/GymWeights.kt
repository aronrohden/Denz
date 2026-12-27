package dk.rohden.denz.data.gym

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.EquipmentEntity
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.data.user.observeWeightUnit
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.gym.BODYWEIGHT_KEY
import dk.rohden.denz.domain.gym.DefaultGym
import dk.rohden.denz.domain.gym.WeightProfile
import dk.rohden.denz.domain.gym.WeightSetup
import dk.rohden.denz.domain.gym.validRange
import dk.rohden.denz.domain.gym.weightProfileOf
import dk.rohden.denz.domain.units.WeightUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/** An equipment type at a gym: whether the gym has it, and the weights to use it with. */
data class EquipmentAtGym(
    val available: Boolean,
    val profile: WeightProfile,
)

/**
 * The weight lookups for other features. A null gym id means the default gym. With no such gym they answer as for one
 * with everything available, and an equipment type that is not there has no weights.
 */
class GymWeights
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val preferences: UserPreferencesRepository,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) {
        @OptIn(ExperimentalCoroutinesApi::class)
        fun observe(
            gymId: String?,
            equipmentId: String,
        ): Flow<EquipmentAtGym> =
            combine(
                database.gymDao().observeLive(),
                preferences.observe(),
                preferences.observeWeightUnit(),
            ) { gyms, stored, unit ->
                val id = gymId ?: (defaultOf(gyms, stored?.defaultGymId) as? DefaultGym.Stored)?.id
                gyms.firstOrNull { it.id == id } to unit
            }.distinctUntilChanged()
                .flatMapLatest { (gym, unit) -> found(gym, equipmentId, unit) }
                // A profile is only built again when what it is built from changes.
                .distinctUntilChanged()
                .map { found ->
                    EquipmentAtGym(found.available, found.setup?.let(::weightProfileOf) ?: WeightProfile.Free)
                }.flowOn(dispatcher)

        suspend fun snapshot(
            gymId: String?,
            equipmentId: String,
        ): EquipmentAtGym = observe(gymId, equipmentId).first()

        private data class Found(
            val available: Boolean,
            val setup: WeightSetup?,
        )

        private fun found(
            gym: GymEntity?,
            equipmentId: String,
            unit: WeightUnit,
        ): Flow<Found> {
            val types = database.equipmentDao().observeLive()
            val configured = gym?.takeUnless { it.everythingAvailable }
            if (configured == null) {
                return types.map { all ->
                    val type = all.firstOrNull { it.id == equipmentId }
                    Found(available = type != null, setup = type?.setup(unit))
                }
            }
            return combine(
                types,
                database.gymInventoryDao().observeLiveEquipment(configured.id),
                database.gymInventoryDao().observeLivePlates(configured.id),
            ) { all, rows, plates ->
                val type = all.firstOrNull { it.id == equipmentId }
                val row = rows.firstOrNull { it.equipmentId == equipmentId }?.takeIf { it.available }
                Found(
                    available = type != null && (row != null || type.defaultKey == BODYWEIGHT_KEY),
                    setup =
                        type?.setup(unit)?.copy(
                            range = row?.let { validRange(it.rangeFromKg, it.rangeToKg, it.rangeStepKg) },
                            barWeightKg = row?.barWeightKg,
                            plates = if (configured.platesUnlimited) null else plates.map { it.toPlate() },
                        ),
                )
            }
        }
    }

private fun EquipmentEntity.setup(unit: WeightUnit) =
    WeightSetup(
        convention = WeightConvention.fromCode(defaultConvention),
        equipmentDefaultKey = defaultKey,
        defaultIncrementKg = defaultIncrementKg,
        unit = unit,
    )
