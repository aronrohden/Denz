package dk.rohden.denz.data.masterdata

import android.content.Context
import android.os.LocaleList
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.R
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.user.toUserPreferences
import dk.rohden.denz.domain.exercise.DEFAULT_COOLDOWN_SECONDS
import dk.rohden.denz.domain.exercise.DEFAULT_PB_MIN_REPS
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.NameWords
import dk.rohden.denz.domain.exercise.PbThreshold
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.validateMovement
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.defaultUnitsFor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

data class ExerciseOption(
    val id: String,
    val equipmentId: String,
    val convention: WeightConvention,
    /** The place in the user's order. */
    val position: Int,
    val name: ExerciseName,
    val equipmentName: String,
    /** What a set must reach to count; null when the tracking type has no threshold. */
    val pbThreshold: PbThreshold? = null,
    val ownPbMinReps: Int? = null,
    val ownPbMinDistanceM: Double? = null,
    /** Only told by [ExerciseRepository.observeByIds], whose options include the archived ones. */
    val archived: Boolean = false,
)

/** An exercise as it is shown: deleted or missing references are already left out. */
data class Exercise(
    val id: String,
    val movement: String,
    val variations: List<Variation>,
    val alternateNames: List<String>,
    val icon: ExerciseIcon,
    /** Null when the icon follows the tracking type. */
    val pickedIcon: ExerciseIcon?,
    val trackingType: TrackingType,
    /** In role order: primary, secondary, tertiary. */
    val muscles: List<MuscleGroup>,
    val cooldownSeconds: Int,
    val archived: Boolean,
    /** In the user's order, without the archived ones. */
    val options: List<ExerciseOption>,
    val name: ExerciseName,
    val archivedOptions: List<ArchivedOption> = emptyList(),
    /** Set on default content only. */
    val defaultKey: String? = null,
) {
    val incomplete: Boolean get() = options.isEmpty()

    /** Stored by a newer app version, in a way this one cannot read. */
    val unsupported: Boolean
        get() = trackingType is TrackingType.Unknown || options.any { it.convention is WeightConvention.Unknown }
}

/** The name with the equipment of [optionId], or without any when the exercise has no such option. */
fun Exercise.nameWith(optionId: String?): ExerciseName = options.firstOrNull { it.id == optionId }?.name ?: name

/** An option that is kept out of sight, but still has its pair of equipment and convention. */
data class ArchivedOption(
    val id: String,
    val equipmentId: String,
    val convention: WeightConvention,
    val position: Int,
    val ownPbMinReps: Int? = null,
    val ownPbMinDistanceM: Double? = null,
)

/** What other features refer to; [optionIds] are the options that a log refers to. */
data class ExerciseReferences(
    val exercise: Boolean = false,
    val optionIds: Set<String> = emptySet(),
)

/** A deleted exercise with the options that went with it, so that both can be brought back. */
data class DeletedExercise(
    val id: String,
    val optionIds: List<String>,
)

/** Archiving and deleting exercises. */
interface ExerciseArchiving {
    fun observeReferences(id: String): Flow<ExerciseReferences>

    fun setArchived(
        id: String,
        archived: Boolean,
    )

    /** Null when the exercise is referred to, and therefore stays. */
    suspend fun delete(id: String): DeletedExercise?

    /** Undoes [delete]. */
    fun restore(deleted: DeletedExercise)
}

data class EquipmentInUse(
    val id: String,
    val name: String,
    val archived: Boolean,
)

/** Every exercise that is not deleted, with what they can be filtered by. */
data class ExerciseLibrary(
    val exercises: List<Exercise> = emptyList(),
    val muscleGroups: List<MuscleGroup> = emptyList(),
    val variations: List<Variation> = emptyList(),
    val equipment: List<EquipmentInUse> = emptyList(),
    val pbMinRepsDefault: Int = DEFAULT_PB_MIN_REPS,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
    val showsDefaultExercises: Boolean = true,
)

/** What a new exercise gets beside its movement. */
data class NewExercise(
    val variationIds: List<String> = emptyList(),
    val alternateNames: List<String> = emptyList(),
    val muscleIds: List<String> = emptyList(),
    val trackingType: TrackingType.Known = TrackingType.Known.REPS_WEIGHT,
    val icon: ExerciseIcon? = null,
    val cooldownSeconds: Int = DEFAULT_COOLDOWN_SECONDS.toInt(),
    val options: List<NewOption> = emptyList(),
)

/** An equipment option to be added, at [position] in the user's order. */
data class NewOption(
    val id: String,
    val equipmentId: String,
    val convention: WeightConvention,
    val position: Int,
    val pbMinReps: Int? = null,
    val pbMinDistanceM: Double? = null,
    val defaultKey: String? = null,
)

interface ExerciseLibrarySource {
    fun observe(): Flow<ExerciseLibrary>

    /**
     * What lists and pickers offer: without the default exercises while the user hides them. What already uses one
     * finds it through [observe].
     */
    fun observeChoosable(): Flow<ExerciseLibrary> =
        observe().map { library ->
            if (library.showsDefaultExercises) library else library.withoutDefaults()
        }
}

// Equipment that only the hidden exercises use is not offered as a filter either.
private fun ExerciseLibrary.withoutDefaults(): ExerciseLibrary {
    val own = exercises.filter { it.defaultKey == null }
    val used =
        own.flatMapTo(mutableSetOf()) { exercise ->
            exercise.options.map { it.equipmentId } + exercise.archivedOptions.map { it.equipmentId }
        }
    return copy(exercises = own, equipment = equipment.filter { it.id in used })
}

class ExerciseRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: DenzDatabase,
        private val queue: LocalUserWriteQueue,
        private val clock: Clock,
        referenceChecks: Set<@JvmSuppressWildcards ExerciseReferenceCheck>,
    ) : ExerciseLibrarySource,
        ExerciseArchiving by ExerciseArchive(database, queue, clock, referenceChecks) {
        override fun observe(): Flow<ExerciseLibrary> =
            combine(
                database.exerciseDao().observeLive(),
                database.exerciseOptionDao().observeLive(),
                database.muscleGroupDao().observeLive(),
                database.variationDao().observeLive(),
                database.userPreferencesDao().observeLive(),
            ) { exercises, options, muscleGroups, variations, stored ->
                val preferences = stored?.toUserPreferences()
                exerciseLibrary(
                    exercises,
                    options,
                    muscleGroups,
                    variations,
                    nameWords,
                    preferences?.pbMinRepsDefault ?: DEFAULT_PB_MIN_REPS,
                ).copy(
                    distanceUnit =
                        preferences?.distanceUnit ?: defaultUnitsFor(LocaleList.getDefault()[0].country).distanceUnit,
                    showsDefaultExercises = preferences?.showDefaultExercises ?: true,
                )
            }

        /**
         * The exercises [ids], archived ones too. Every option of them is in [Exercise.options], archived ones too,
         * so that a logged one can still be named.
         */
        fun observeByIds(ids: Set<String>): Flow<List<Exercise>> =
            combine(
                database.exerciseDao().observeByIds(ids.toList()),
                database.exerciseOptionDao().observeForExercises(ids.toList()),
                database.muscleGroupDao().observeLive(),
                database.variationDao().observeLive(),
                database.userPreferencesDao().observeLive(),
            ) { exercises, options, muscleGroups, variations, preferences ->
                val archived = options.filter { it.option.archived }.mapTo(mutableSetOf()) { it.option.id }
                exerciseLibrary(
                    exercises,
                    options.map { it.copy(option = it.option.copy(archived = false)) },
                    muscleGroups,
                    variations,
                    nameWords,
                    preferences?.toUserPreferences()?.pbMinRepsDefault ?: DEFAULT_PB_MIN_REPS,
                ).exercises.map { exercise ->
                    exercise.copy(options = exercise.options.map { it.copy(archived = it.id in archived) })
                }
            }.distinctUntilChanged()

        /**
         * The muscles the exercise [id] works, all counting the same whatever their role. Archived groups count,
         * deleted ones do not.
         */
        fun observeMusclesWorked(id: String): Flow<Set<MuscleGroup>> =
            observe().map { library ->
                library.exercises
                    .firstOrNull { it.id == id }
                    ?.muscles
                    .orEmpty()
                    .toSet()
            }

        /**
         * Changes the movement of the exercise [id], or adds the exercise with [new] when there is none yet. An invalid
         * movement is not stored, and a deleted exercise stays deleted.
         */
        fun saveMovement(
            id: String,
            movement: String,
            new: NewExercise,
        ) = queue.enqueueTransaction(database) {
            val valid = validateMovement(movement) as? NameResult.Valid ?: return@enqueueTransaction
            if (database.exerciseDao().findByIdIncludingDeleted(id) == null) {
                val now = clock.instant()
                database.exerciseDao().insert(listOf(newExercise(id, valid.name, new, now)))
                database.exerciseOptionDao().insert(new.options.map { newOption(id, it, now) })
            } else {
                database.changeExercise(id, clock) { row, now -> row.withMovement(valid.name, now) }
            }
        }

        /** In the order they were picked, at most two. Does nothing when there is no such exercise. */
        fun setVariations(
            id: String,
            variationIds: List<String>,
        ) = edit(id) { row, now -> row.withVariations(variationIds, now) }

        /** In role order: primary, secondary, tertiary. Does nothing when there is no such exercise. */
        fun setMuscles(
            id: String,
            muscleIds: List<String>,
        ) = edit(id) { row, now -> row.withMuscles(muscleIds, now) }

        /** [names] are already checked. Does nothing when there is no such exercise. */
        fun setAlternateNames(
            id: String,
            names: List<String>,
        ) = edit(id) { row, now -> row.withAlternateNames(names, now) }

        /** An unsupported or referred to exercise keeps its tracking type, as does one that does not exist. */
        fun setTrackingType(
            id: String,
            trackingType: TrackingType.Known,
        ) = queue.enqueueTransaction(database) {
            if (database.hasSupportedExercise(id) && !observeReferences(id).first().exercise) {
                database.changeExercise(id, clock) { row, now -> row.withTrackingType(trackingType, now) }
            }
        }

        fun setIcon(
            id: String,
            icon: ExerciseIcon,
        ) = edit(id) { row, now -> row.withIcon(icon, now) }

        fun setCooldown(
            id: String,
            seconds: Int,
        ) = edit(id) { row, now -> row.withCooldown(seconds, now) }

        private fun edit(
            id: String,
            change: (ExerciseEntity, Instant) -> ExerciseEntity,
        ) = queue.enqueueTransaction(database) { database.changeExercise(id, clock, change) }

        /** The words that generated names can add. */
        val nameWords: NameWords
            get() =
                NameWords(
                    weighted = context.getString(R.string.convention_weighted),
                    assisted = context.getString(R.string.convention_assisted),
                    conventions =
                        mapOf(
                            WeightConvention.Known.TOTAL_INCL_BAR to R.string.name_convention_total_incl_bar,
                            WeightConvention.Known.PER_HAND to R.string.name_convention_per_hand,
                            WeightConvention.Known.SINGLE to R.string.name_convention_single,
                            WeightConvention.Known.STACK to R.string.name_convention_stack,
                            WeightConvention.Known.BODYWEIGHT to R.string.name_convention_bodyweight,
                            WeightConvention.Known.WEIGHTED to R.string.name_convention_weighted,
                            WeightConvention.Known.ASSISTED to R.string.name_convention_assisted,
                        ).mapValues { context.getString(it.value) },
                )
    }
