package dk.rohden.denz.portable.data

import androidx.room.withTransaction
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.ExerciseEntity
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.exercise.ExerciseNames
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.resolveReferences
import dk.rohden.denz.domain.portable.PortableFileV1
import dk.rohden.denz.domain.portable.PortableValidator
import dk.rohden.denz.domain.portable.StoredEquipment
import dk.rohden.denz.domain.portable.StoredExercise
import dk.rohden.denz.domain.portable.StoredMuscleGroup
import dk.rohden.denz.domain.portable.StoredOption
import dk.rohden.denz.domain.portable.StoredVariation
import dk.rohden.denz.domain.portable.exerciseShareFile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** A file to share, and what to call it. */
data class ExportedUnit(
    val name: String,
    val file: PortableFileV1,
)

/** Exercises as units of a file. */
class ExerciseUnitHandler
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val repository: ExerciseRepository,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) {
        /** Null when the exercise is gone, archived or unsupported, or cannot be made into a valid file. */
        suspend fun export(exerciseId: String): ExportedUnit? {
            val stored = database.withTransaction { read(exerciseId) } ?: return null
            return withContext(dispatcher) { build(stored) }
        }

        private fun build(stored: StoredExercise): ExportedUnit? {
            val file = exerciseShareFile(stored)
            if (PortableValidator.validate(file) != null) return null
            val exercise = file.exercises.single()
            val variations = file.variations.associate { it.ref to it.name }
            val name =
                ExerciseNames.name(
                    exercise.variations.map(variations::getValue),
                    exercise.movement,
                    TrackingType.fromCode(exercise.trackingType),
                    repository.nameWords,
                )
            return ExportedUnit(name.full, file)
        }

        private suspend fun read(exerciseId: String): StoredExercise? {
            val exercise =
                database
                    .exerciseDao()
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
        private suspend fun options(exerciseId: String): List<StoredOption> {
            val equipment =
                database.equipmentDao().findLive().associate {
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
            return database
                .exerciseOptionDao()
                .findLive()
                .filter { it.exerciseId == exerciseId && !it.archived }
                .sortedWith(compareBy({ it.position }, { it.id }))
                .mapNotNull { option ->
                    equipment[option.equipmentId]?.let {
                        StoredOption(it, option.convention, option.pbMinReps, option.pbMinDistanceM, option.defaultKey)
                    }
                }
        }

        private suspend fun stored(
            exercise: ExerciseEntity,
            options: List<StoredOption>,
        ): StoredExercise {
            val groups =
                database.muscleGroupDao().findLive().associate {
                    it.id to StoredMuscleGroup(it.id, it.name, it.recoverySeconds, it.defaultKey)
                }
            val variations =
                database.variationDao().findLive().associate { it.id to StoredVariation(it.id, it.name, it.defaultKey) }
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
    }
