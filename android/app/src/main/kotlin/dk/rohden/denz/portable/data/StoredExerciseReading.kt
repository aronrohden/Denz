package dk.rohden.denz.portable.data

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.ExerciseEntity
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.resolveReferences
import dk.rohden.denz.domain.portable.StoredEquipment
import dk.rohden.denz.domain.portable.StoredExercise
import dk.rohden.denz.domain.portable.StoredMuscleGroup
import dk.rohden.denz.domain.portable.StoredOption
import dk.rohden.denz.domain.portable.StoredVariation

/** Null when the exercise is gone, archived or unsupported. For a caller that is in a transaction. */
internal suspend fun DenzDatabase.storedExercise(exerciseId: String): StoredExercise? {
    val exercise =
        exerciseDao()
            .findByIdIncludingDeleted(exerciseId)
            ?.takeIf { it.deletedAt == null && !it.archived }
            ?: return null
    val options = options(exerciseId)
    val unsupported =
        TrackingType.fromCode(exercise.trackingType) is TrackingType.Unknown ||
            options.any { WeightConvention.fromCode(it.convention) is WeightConvention.Unknown }
    return if (unsupported) null else stored(exercise, options)
}

/** The live options in the user's order, without those whose equipment type is gone. */
private suspend fun DenzDatabase.options(exerciseId: String): List<StoredOption> {
    val equipment =
        equipmentDao().findLive().associate {
            it.id to
                StoredEquipment(
                    it.id,
                    it.name,
                    it.defaultConvention,
                    it.defaultIncrementKg,
                    it.showInName,
                    it.defaultKey,
                )
        }
    return exerciseOptionDao()
        .findLive()
        .filter { it.exerciseId == exerciseId && !it.archived }
        .sortedWith(compareBy({ it.position }, { it.id }))
        .mapNotNull { option ->
            equipment[option.equipmentId]?.let {
                StoredOption(it, option.convention, option.pbMinReps, option.pbMinDistanceM, option.defaultKey)
            }
        }
}

private suspend fun DenzDatabase.stored(
    exercise: ExerciseEntity,
    options: List<StoredOption>,
): StoredExercise {
    val groups =
        muscleGroupDao().findLive().associate {
            it.id to StoredMuscleGroup(it.id, it.name, it.recoverySeconds, it.defaultKey)
        }
    val variations =
        variationDao().findLive().associate { it.id to StoredVariation(it.id, it.name, it.defaultKey) }
    return StoredExercise(
        movement = exercise.movement,
        variations = resolveReferences(listOf(exercise.variation1Id, exercise.variation2Id), variations),
        alsoKnownAs = exercise.alsoKnownAs,
        icon = exercise.icon,
        trackingType = exercise.trackingType,
        muscles =
            resolveReferences(
                listOf(exercise.primaryMuscleId, exercise.secondaryMuscleId, exercise.tertiaryMuscleId),
                groups,
            ),
        cooldownSeconds = exercise.cooldownSeconds,
        defaultKey = exercise.defaultKey,
        options = options,
    )
}
