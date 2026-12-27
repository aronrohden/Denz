package dk.rohden.denz.domain.portable

import dk.rohden.denz.domain.exercise.AlternateNamesResult
import dk.rohden.denz.domain.exercise.COOLDOWN_SECONDS
import dk.rohden.denz.domain.exercise.COOLDOWN_STEP_SECONDS
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.MetricSet
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.PB_MIN_REPS
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.isValidPbDistanceM
import dk.rohden.denz.domain.exercise.parseAlternateNames
import dk.rohden.denz.domain.exercise.validateMovement

// The rules for exercises and exercise blocks.

internal suspend fun Checks.exercise(
    exercise: ExerciseV1,
    file: PortableFileV1,
) {
    defaultKey(exercise.defaultKey, DefaultKeyPrefix.EXERCISE)
    check(
        InvalidCategory.TEXT,
        validateMovement(exercise.movement) is NameResult.Valid && exercise.movement.hasNoRefusedCharacter(),
    )
    check(InvalidCategory.TEXT, exercise.alsoKnownAs?.let(::areValidAlternateNames) != false)
    check(InvalidCategory.CODE, exercise.icon == null || ExerciseIcon.fromCode(exercise.icon) != null)
    check(InvalidCategory.CODE, TrackingType.fromCode(exercise.trackingType) is TrackingType.Known)
    referringTo(exercise.variations, file.variations.map { it.ref }, Limits.VARIATIONS_PER_EXERCISE)
    referringTo(exercise.muscles, file.muscleGroups.map { it.ref }, Limits.MUSCLES_PER_EXERCISE)
    cooldown(exercise.cooldownSeconds)
    options(exercise.options, file.equipment.mapTo(mutableSetOf()) { it.ref })
}

private fun areValidAlternateNames(names: String): Boolean =
    parseAlternateNames(names) is AlternateNamesResult.Valid && names.hasNoRefusedCharacter()

private suspend fun Checks.referringTo(
    refs: List<String>,
    targets: List<String>,
    limit: Int,
) {
    check(InvalidCategory.RANGE, refs.size <= limit)
    check(InvalidCategory.REFERENCE, refs.size == refs.toSet().size && targets.toSet().containsAll(refs))
}

private suspend fun Checks.cooldown(seconds: Int) =
    check(InvalidCategory.RANGE, seconds in COOLDOWN_SECONDS && seconds % COOLDOWN_STEP_SECONDS == 0)

private suspend fun Checks.options(
    options: List<OptionV1>,
    equipmentRefs: Set<String>,
) {
    check(InvalidCategory.LIMIT, options.size <= Limits.OPTIONS_PER_EXERCISE)
    val pairs = options.map { it.equipment to it.convention }
    check(InvalidCategory.REFERENCE, pairs.size == pairs.toSet().size)
    options.forEach { option ->
        check(InvalidCategory.REFERENCE, option.equipment in equipmentRefs)
        convention(option.convention)
        check(InvalidCategory.RANGE, option.pbMinReps?.let { it in PB_MIN_REPS } != false)
        check(InvalidCategory.RANGE, option.pbMinDistanceM?.let(::isValidPbDistanceM) != false)
        defaultKey(option.defaultKey, DefaultKeyPrefix.OPTION)
    }
}

internal suspend fun Checks.block(
    block: ExerciseBlockV1,
    file: PortableFileV1,
) {
    val exercise = file.exercises.firstOrNull { it.ref == block.exercise }
    check(InvalidCategory.REFERENCE, exercise != null)
    check(InvalidCategory.REFERENCE, block.option == null || block.option in exercise?.options.orEmpty().indices)
    check(InvalidCategory.TEXT, block.notes?.let(::isValidNotes) != false)
    check(InvalidCategory.RANGE, block.sets.isNotEmpty())
    check(InvalidCategory.LIMIT, block.sets.size <= Limits.SETS_PER_BLOCK)
    val trackingType = exercise?.let { TrackingType.fromCode(it.trackingType) } as? TrackingType.Known
    block.sets.forEach { set(it, trackingType?.metrics ?: MetricSet()) }
}

private fun isValidNotes(notes: String): Boolean =
    notes.codePointCount(0, notes.length) <= Limits.NOTES_CODE_POINTS &&
        notes.codePoints().allMatch {
            val type = Character.getType(it).toByte()
            it == '\n'.code || it == '\r'.code || (type != Character.CONTROL && type != Character.SURROGATE)
        }

private suspend fun Checks.set(
    set: SetV1,
    metrics: MetricSet,
) {
    check(InvalidCategory.CODE, SetKind.entries.any { it.code == set.kind })
    val onlyTracked =
        (metrics.reps || set.reps == null) &&
            (metrics.weight || set.weightKg == null) &&
            (metrics.time || set.durationSeconds == null) &&
            (metrics.distance || set.distanceM == null)
    check(InvalidCategory.CODE, onlyTracked)
    check(InvalidCategory.RANGE, set.reps?.let { it in Limits.SET_REPS } != false)
    check(InvalidCategory.RANGE, set.weightKg?.let { it in 0.0..Limits.SET_MAX_WEIGHT_KG } != false)
    check(InvalidCategory.RANGE, set.durationSeconds?.let { it in Limits.SET_DURATION_SECONDS } != false)
    check(InvalidCategory.RANGE, set.distanceM?.let(::isValidPbDistanceM) != false)
    set.cooldownSeconds?.let { cooldown(it) }
}
