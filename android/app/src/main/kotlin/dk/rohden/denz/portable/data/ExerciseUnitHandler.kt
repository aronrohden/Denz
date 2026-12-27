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
import dk.rohden.denz.domain.portable.ExerciseV1
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.portable.PortableValidator
import dk.rohden.denz.domain.portable.StoredExercise
import dk.rohden.denz.domain.portable.exerciseShareFile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.time.Instant
import javax.inject.Inject

/** A file to share, and what to call it. */
data class ExportedUnit(
    val name: String,
    val file: PortableFileV3,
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

        override suspend fun needs(file: PortableFileV3): Map<String, List<String>> =
            file.exercises.associate { item ->
                val needed =
                    if (default(item) == null) {
                        item.muscles + item.variations + item.options.map { it.equipment }
                    } else {
                        emptyList()
                    }
                item.ref to needed
            }

        override suspend fun plan(
            file: PortableFileV3,
            planned: Map<String, PlannedRow>,
            needed: Set<String>,
            target: ImportTarget?,
        ): SectionPlan {
            val rows = mutableMapOf<String, PlannedRow>()
            val reused = mutableSetOf<String>()
            val new = mutableListOf<NewExerciseRow>()
            var root: PlannedRoot? = null
            for (item in file.exercises.filter { it.ref in needed }) {
                val default = default(item)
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

        private suspend fun default(item: ExerciseV1) =
            defaults.liveDefault("exercise", item.defaultKey, database.exerciseDao()::findByIdIncludingDeleted)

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
            val stored = database.withTransaction { database.storedExercise(exerciseId) } ?: return null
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
    }
