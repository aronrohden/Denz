package dk.rohden.denz.domain.portable

import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.gym.Plate
import dk.rohden.denz.domain.gym.presentPlates
import dk.rohden.denz.domain.gym.validBarWeightKg
import dk.rohden.denz.domain.gym.validRange

/** An equipment row of a stored gym, whose equipment type is not deleted. */
data class StoredGymEquipment(
    val equipment: StoredEquipment,
    val available: Boolean,
    val rangeFromKg: Double?,
    val rangeToKg: Double?,
    val rangeStepKg: Double?,
    val barWeightKg: Double?,
)

data class StoredGym(
    val name: String,
    val everythingAvailable: Boolean,
    val platesUnlimited: Boolean,
    val equipment: List<StoredGymEquipment>,
    val plates: List<Plate>,
)

/**
 * The file that shares [gym]. Values that break the rules are left out, so that the file can always be imported. An
 * own equipment type that the gym does not have needs no entry, as none means not available.
 */
fun gymShareFile(gym: StoredGym): PortableFileV2 {
    val entries =
        gym.equipment
            .filter { it.equipment.defaultKey != null || it.available }
            .filter { WeightConvention.fromCode(it.equipment.defaultConvention) is WeightConvention.Known }
            .sortedByDescending { it.available }
            .take(Limits.EQUIPMENT)
    val equipment =
        dependencies(entries.map { it.equipment }, StoredEquipment::name, StoredEquipment::defaultKey)
            .referenced("q")
    val entryById = entries.associateBy { it.equipment.id }
    val root = RootV1(UnitType.GYM.code, "g1")

    return PortableFileV2(
        format = SHARE_FORMAT,
        schemaVersion = SCHEMA_VERSION,
        root = root,
        equipment =
            equipment.map { (dependency, ref) ->
                equipmentItem(ref, dependency, dependency.item.defaultConvention)
            },
        gyms =
            listOf(
                GymV2(
                    ref = root.ref,
                    name = cleanedName(gym.name, NAME_MAX_CODE_POINTS),
                    everythingAvailable = gym.everythingAvailable,
                    platesUnlimited = gym.platesUnlimited,
                    equipment =
                        equipment.map { (dependency, ref) -> entryById.getValue(dependency.item.id).entry(ref) },
                    plates =
                        presentPlates(gym.plates)
                            .distinctBy { it.grams }
                            .map { PlateV2(it.weightKg, it.pairs) },
                ),
            ),
    )
}

private fun StoredGymEquipment.entry(ref: String): GymEquipmentV2 {
    val range = validRange(rangeFromKg, rangeToKg, rangeStepKg)
    return GymEquipmentV2(
        equipment = ref,
        available = available,
        rangeFromKg = range?.fromKg,
        rangeToKg = range?.toKg,
        rangeStepKg = range?.stepKg,
        barWeightKg = validBarWeightKg(barWeightKg),
    )
}
