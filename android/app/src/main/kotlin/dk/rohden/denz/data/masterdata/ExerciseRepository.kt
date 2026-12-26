package dk.rohden.denz.data.masterdata

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.R
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.ExerciseNames
import dk.rohden.denz.domain.exercise.MOVEMENT_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.NameWords
import dk.rohden.denz.domain.exercise.NamedOption
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.exercise.cutForDisplay
import dk.rohden.denz.domain.exercise.recoveryHours
import dk.rohden.denz.domain.exercise.resolveReferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

data class ExerciseOption(
    val id: String,
    val equipmentId: String,
    val convention: WeightConvention,
    val name: ExerciseName,
    val equipmentName: String,
)

/** An exercise as it is shown: deleted or missing references are already left out. */
data class Exercise(
    val id: String,
    val movement: String,
    val variations: List<Variation>,
    val alternateNames: List<String>,
    val icon: ExerciseIcon,
    val trackingType: TrackingType,
    /** In role order: primary, secondary, tertiary. */
    val muscles: List<MuscleGroup>,
    val archived: Boolean,
    /** In the user's order, without the archived ones. */
    val options: List<ExerciseOption>,
    val name: ExerciseName,
) {
    val incomplete: Boolean get() = options.isEmpty()

    /** Stored by a newer app version, in a way this one cannot read. */
    val unsupported: Boolean
        get() = trackingType is TrackingType.Unknown || options.any { it.convention is WeightConvention.Unknown }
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
)

interface ExerciseLibrarySource {
    fun observe(): Flow<ExerciseLibrary>
}

class ExerciseRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: DenzDatabase,
    ) : ExerciseLibrarySource {
        override fun observe(): Flow<ExerciseLibrary> =
            combine(
                database.exerciseDao().observeLive(),
                database.exerciseOptionDao().observeLive(),
                database.muscleGroupDao().observeLive(),
                database.variationDao().observeLive(),
                ::library,
            )

        private fun library(
            exercises: List<ExerciseEntity>,
            options: List<OptionWithEquipment>,
            muscleGroups: List<MuscleGroupEntity>,
            variations: List<VariationEntity>,
        ): ExerciseLibrary {
            val words = nameWords()
            val groups =
                muscleGroups.map {
                    MuscleGroup(
                        it.id,
                        it.name.cutForDisplay(NAME_MAX_CODE_POINTS),
                        recoveryHours(it.recoverySeconds),
                        it.archived,
                    )
                }
            val liveVariations =
                variations.map { Variation(it.id, it.name.cutForDisplay(NAME_MAX_CODE_POINTS), it.archived) }
            val groupsById = groups.associateBy { it.id }
            val variationsById = liveVariations.associateBy { it.id }
            val optionsByExercise =
                options
                    .filterNot { it.option.archived }
                    .sortedWith(compareBy({ it.option.position }, { it.option.id }))
                    .groupBy { it.option.exerciseId }
            return ExerciseLibrary(
                exercises =
                    exercises.map {
                        exercise(it, optionsByExercise[it.id].orEmpty(), groupsById, variationsById, words)
                    },
                muscleGroups = groups,
                variations = liveVariations,
                equipment =
                    options
                        .distinctBy { it.option.equipmentId }
                        .map {
                            EquipmentInUse(it.option.equipmentId, it.shownName(), it.equipmentArchived)
                        },
            )
        }

        private fun OptionWithEquipment.shownName() = equipmentName.cutForDisplay(NAME_MAX_CODE_POINTS)

        private fun exercise(
            stored: ExerciseEntity,
            options: List<OptionWithEquipment>,
            groups: Map<String, MuscleGroup>,
            variations: Map<String, Variation>,
            words: NameWords,
        ): Exercise {
            val trackingType = TrackingType.fromCode(stored.trackingType)
            val chosenVariations = resolveReferences(listOf(stored.variation1Id, stored.variation2Id), variations)
            val variationNames = chosenVariations.map { it.name }
            val movement = stored.movement.cutForDisplay(MOVEMENT_MAX_CODE_POINTS)
            val named =
                options.map {
                    NamedOption(
                        id = it.option.id,
                        equipment = it.shownName(),
                        showInName = it.equipmentShowInName,
                        convention = WeightConvention.fromCode(it.option.convention),
                    )
                }
            return Exercise(
                id = stored.id,
                movement = movement,
                variations = chosenVariations,
                alternateNames =
                    stored.alsoKnownAs
                        ?.split(',')
                        .orEmpty()
                        .map { it.trim().cutForDisplay(MOVEMENT_MAX_CODE_POINTS) }
                        .filter { it.isNotEmpty() },
                icon =
                    ExerciseIcon.fromCode(stored.icon)
                        ?: (trackingType as? TrackingType.Known)?.defaultIcon
                        ?: ExerciseIcon.REPS_WEIGHT,
                trackingType = trackingType,
                muscles =
                    resolveReferences(
                        listOf(stored.primaryMuscleId, stored.secondaryMuscleId, stored.tertiaryMuscleId),
                        groups,
                    ),
                archived = stored.archived,
                options =
                    named.zip(options) { option, row ->
                        ExerciseOption(
                            id = option.id,
                            equipmentId = row.option.equipmentId,
                            convention = option.convention,
                            name =
                                ExerciseNames.name(variationNames, movement, trackingType, words, option, named),
                            equipmentName = option.equipment,
                        )
                    },
                name = ExerciseNames.name(variationNames, movement, trackingType, words),
            )
        }

        private fun nameWords() =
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
