package dk.rohden.denz.domain.portable

import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.isValidIncrementKg
import dk.rohden.denz.domain.exercise.validateName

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

internal suspend fun Checks.gym(gym: GymV2) {
    defaultKey(gym.defaultKey, DefaultKeyPrefix.GYM)
    name(gym.name)
}
