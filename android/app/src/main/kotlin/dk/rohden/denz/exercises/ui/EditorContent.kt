package dk.rohden.denz.exercises.ui

import dk.rohden.denz.data.masterdata.Equipment
import dk.rohden.denz.data.masterdata.ExerciseLibrary
import dk.rohden.denz.data.masterdata.ExerciseReferences
import dk.rohden.denz.data.masterdata.MuscleGroup
import dk.rohden.denz.data.masterdata.Variation
import dk.rohden.denz.designsystem.SelectOption
import dk.rohden.denz.domain.exercise.ExistingName
import dk.rohden.denz.domain.exercise.HintCandidates
import dk.rohden.denz.domain.exercise.HintedExercise
import dk.rohden.denz.domain.exercise.NAME_MAX_CODE_POINTS
import dk.rohden.denz.domain.exercise.cutForDisplay
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn

/** What the editor needs of the whole library, prepared once for each change of it. */
internal class EditorContent(
    exerciseId: String,
    val library: ExerciseLibrary,
    val equipment: List<Equipment>,
    val references: ExerciseReferences,
) {
    val stored = library.exercises.firstOrNull { it.id == exerciseId }
    val variationsById = library.variations.associateBy { it.id }
    val groupsById = library.muscleGroups.associateBy { it.id }
    val variationChoices =
        library.variations
            .filterNot { it.archived }
            .sortedByName(Variation::name)
            .map { SelectOption(it.id, it.name) }
    val muscleChoices =
        library.muscleGroups
            .filterNot { it.archived }
            .sortedByName(MuscleGroup::name)
            .map { SelectOption(it.id, it.name) }

    /** The types that can be added. */
    val equipmentChoices =
        equipment
            .filterNot { it.archived }
            .sortedByName(Equipment::name)
            .map { SelectOption(it.id, it.name.cutForDisplay(NAME_MAX_CODE_POINTS)) }
    val variationNames = library.variations.map { ExistingName(it.name, it.archived) }
    val muscleNames = library.muscleGroups.map { ExistingName(it.name, it.archived) }
    val hints =
        HintCandidates(
            others =
                library.exercises
                    .filter { it.id != exerciseId }
                    .map { other ->
                        HintedExercise(
                            name = other.name.full,
                            movement = other.movement,
                            variationIds = other.variations.mapTo(mutableSetOf()) { it.id },
                            alternateNames = other.alternateNames,
                        )
                    },
            variations = library.variations.map { it.name },
            equipment = equipment.map { it.name },
        )
}

/** Prepared on [dispatcher], along with all that the sources do to get there. */
internal fun editorContent(
    exerciseId: String,
    library: Flow<ExerciseLibrary>,
    equipment: Flow<List<Equipment>>,
    references: Flow<ExerciseReferences>,
    dispatcher: CoroutineDispatcher,
): Flow<EditorContent> =
    combine(library, equipment, references) { all, types, referred ->
        EditorContent(exerciseId, all, types, referred)
    }.flowOn(dispatcher)
