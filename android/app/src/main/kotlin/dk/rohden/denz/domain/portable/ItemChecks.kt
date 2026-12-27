package dk.rohden.denz.domain.portable

import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.isValidIncrementKg
import dk.rohden.denz.domain.exercise.validateName
import dk.rohden.denz.domain.gym.MAX_PLATE_WEIGHTS
import dk.rohden.denz.domain.gym.PLATE_PAIRS
import dk.rohden.denz.domain.gym.isValidPlateWeightKg
import dk.rohden.denz.domain.gym.plateGrams
import dk.rohden.denz.domain.gym.validBarWeightKg
import dk.rohden.denz.domain.gym.validRange

// The rules for muscle groups, equipment, variations and gyms. Each check that fails yields its category.

internal typealias Checks = SequenceScope<InvalidCategory>

internal suspend fun Checks.check(
    category: InvalidCategory,
    holds: Boolean,
) {
    if (!holds) yield(category)
}

internal suspend fun Checks.defaultKey(
    key: String?,
    prefix: DefaultKeyPrefix,
) = check(InvalidCategory.TEXT, key == null || isValidDefaultKey(key, prefix))

internal fun String.hasNoRefusedCharacter(): Boolean = codePoints().noneMatch(::isRefusedInName)

internal suspend fun Checks.name(name: String) =
    check(InvalidCategory.TEXT, validateName(name, emptyList()) is NameResult.Valid && name.hasNoRefusedCharacter())

internal suspend fun Checks.muscleGroup(group: MuscleGroupV1) {
    defaultKey(group.defaultKey, DefaultKeyPrefix.MUSCLE)
    name(group.name)
    val whole = group.recoverySeconds % Limits.RECOVERY_STEP_SECONDS == 0
    check(InvalidCategory.RANGE, group.recoverySeconds in 0..Limits.MAX_RECOVERY_SECONDS && whole)
}

internal suspend fun Checks.equipment(equipment: EquipmentV1) {
    defaultKey(equipment.defaultKey, DefaultKeyPrefix.EQUIPMENT)
    name(equipment.name)
    convention(equipment.defaultConvention)
    check(InvalidCategory.RANGE, equipment.defaultIncrementKg?.let(::isValidIncrementKg) != false)
}

internal suspend fun Checks.convention(code: String) =
    check(InvalidCategory.CODE, WeightConvention.fromCode(code) is WeightConvention.Known)

internal suspend fun Checks.variation(variation: VariationV1) {
    defaultKey(variation.defaultKey, DefaultKeyPrefix.VARIATION)
    name(variation.name)
}

internal suspend fun Checks.gym(
    gym: GymV2,
    equipmentRefs: Set<String>,
) {
    defaultKey(gym.defaultKey, DefaultKeyPrefix.GYM)
    name(gym.name)
    check(InvalidCategory.LIMIT, gym.equipment.size <= Limits.EQUIPMENT)
    val refs = gym.equipment.map { it.equipment }
    check(InvalidCategory.REFERENCE, refs.size == refs.toSet().size && equipmentRefs.containsAll(refs))
    gym.equipment.forEach { gymDetail(it) }
    check(InvalidCategory.LIMIT, gym.plates.size <= MAX_PLATE_WEIGHTS)
    gym.plates.forEach {
        check(InvalidCategory.RANGE, isValidPlateWeightKg(it.weightKg) && it.pairs in PLATE_PAIRS)
    }
    // Only reached with weights that are in range, which is what gives them a number of grams.
    val grams = gym.plates.map { plateGrams(it.weightKg) }
    check(InvalidCategory.RANGE, grams.size == grams.toSet().size)
}

private suspend fun Checks.gymDetail(entry: GymEquipmentV2) {
    val noRange = entry.rangeFromKg == null && entry.rangeToKg == null && entry.rangeStepKg == null
    check(InvalidCategory.RANGE, noRange || validRange(entry.rangeFromKg, entry.rangeToKg, entry.rangeStepKg) != null)
    check(InvalidCategory.RANGE, entry.barWeightKg == null || validBarWeightKg(entry.barWeightKg) != null)
}
