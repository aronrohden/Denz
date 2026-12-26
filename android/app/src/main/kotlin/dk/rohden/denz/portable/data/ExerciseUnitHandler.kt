package dk.rohden.denz.portable.data

import androidx.room.withTransaction
import dk.rohden.denz.R
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.DefaultContent
import dk.rohden.denz.data.masterdata.ExerciseEntity
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.exerciseLibrary
import dk.rohden.denz.data.masterdata.metadata
import dk.rohden.denz.data.masterdata.newExercise
import dk.rohden.denz.data.masterdata.newOption
import dk.rohden.denz.data.masterdata.withMetadata
import dk.rohden.denz.data.sync.deleteRecord
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.exercise.DEFAULT_PB_MIN_REPS
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.ExerciseNames
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.resolveReferences
import dk.rohden.denz.domain.portable.ExerciseV1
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
import java.time.Instant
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
        private val defaults: DefaultContent,
        private val ids: IdGenerator,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) : UnitHandler {
        override val order = 3
        override val countLabel = R.plurals.import_count_exercise

        override suspend fun plan(
            file: PortableFileV1,
            planned: Map<String, PlannedRow>,
        ): SectionPlan {
            val rows = mutableMapOf<String, PlannedRow>()
            val reused = mutableSetOf<String>()
            val new = mutableListOf<NewExerciseRow>()
            var root: PlannedRoot? = null
            for (item in file.exercises) {
                val default =
                    defaults.liveDefault("exercise", item.defaultKey, database.exerciseDao()::findByIdIncludingDeleted)
                val shown =
                    if (default != null) {
                        reused += default.id
                        shown(default)
                    } else {
                        newExerciseRow(item, planned, ids).also { new += it }.shown(item, planned)
                    }
                rows[item.ref] = PlannedRow(shown.id, shown.name)
                if (item.ref == file.root?.ref) root = shown
            }
            return SectionPlan(
                rows = rows,
                reused = reused,
                created = new.map { it.id },
                insert = { now -> insert(new, now) },
                root = root,
            )
        }

        override suspend fun isLive(id: String): Boolean =
            database.exerciseDao().findByIdIncludingDeleted(id)?.let { it.deletedAt == null } == true

        override suspend fun delete(
            ids: List<String>,
            now: Instant,
        ) {
            val deleted = ids.toSet()
            val options = database.exerciseOptionDao()
            options
                .findLive()
                .filter { it.exerciseId in deleted }
                .forEach { options.update(it.withMetadata(deleteRecord(it.metadata(), now))) }
            val exercises = database.exerciseDao()
            ids.forEach { id ->
                exercises.findByIdIncludingDeleted(id)?.let {
                    exercises.update(it.withMetadata(deleteRecord(it.metadata(), now)))
                }
            }
        }

        private fun NewExerciseRow.shown(
            item: ExerciseV1,
            planned: Map<String, PlannedRow>,
        ): PlannedRoot {
            val variations =
                item.variations
                    .map { planned.getValue(it) }
                    .distinctBy { it.id }
                    .map { it.name }
            val name = ExerciseNames.name(variations, movement, exercise.trackingType, repository.nameWords)
            val icon = exercise.icon ?: exercise.trackingType.defaultIcon
            return PlannedRoot(id, name.full, R.string.import_type_exercise, icon)
        }

        // As the app shows the user's own exercise. Its options do not change its name.
        private suspend fun shown(stored: ExerciseEntity): PlannedRoot {
            val exercise =
                exerciseLibrary(
                    exercises = listOf(stored),
                    options = emptyList(),
                    muscleGroups = emptyList(),
                    variations = database.variationDao().findLive(),
                    words = repository.nameWords,
                    pbMinRepsDefault = DEFAULT_PB_MIN_REPS,
                ).exercises.single()
            return PlannedRoot(exercise.id, exercise.name.full, R.string.import_type_exercise, exercise.icon)
        }

        private suspend fun insert(
            new: List<NewExerciseRow>,
            now: Instant,
        ) {
            database.exerciseDao().insert(new.map { newExercise(it.id, it.movement, it.exercise, now) })
            database.exerciseOptionDao().insert(
                new.flatMap { row -> row.exercise.options.map { newOption(row.id, it, now) } },
            )
        }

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
