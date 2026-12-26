package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.ExerciseLibrary
import dk.rohden.denz.data.masterdata.ExerciseOption
import dk.rohden.denz.designsystem.SelectOption
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.ExerciseSearch
import dk.rohden.denz.domain.exercise.searchWords
import java.text.CollationKey
import java.text.Collator

@Immutable
data class ExerciseRow(
    val id: String,
    val name: ExerciseName,
    val icon: ExerciseIcon,
    val muscles: List<String>,
    val equipment: List<String>,
    val incomplete: Boolean,
    val unsupported: Boolean,
    val archived: Boolean,
    /** The alternate names that the search text was found in, when the name itself did not match. */
    val alsoKnownAs: String? = null,
    /** Set where each row is one equipment option, as in the picker. */
    val optionId: String? = null,
)

/** Several choices within a kind widen it; the kinds narrow each other. */
@Immutable
data class ExerciseFilters(
    val muscleIds: Set<String> = emptySet(),
    val equipmentIds: Set<String> = emptySet(),
    val variationIds: Set<String> = emptySet(),
    val showArchived: Boolean = false,
) {
    val active: Boolean
        get() = muscleIds.isNotEmpty() || equipmentIds.isNotEmpty() || variationIds.isNotEmpty() || showArchived
}

@Immutable
data class ActionsTarget(
    val exerciseId: String,
    val canDelete: Boolean,
)

@Immutable
data class ExercisesUiState(
    val loaded: Boolean = false,
    val query: String = "",
    val filters: ExerciseFilters = ExerciseFilters(),
    val muscleChoices: List<SelectOption> = emptyList(),
    val equipmentChoices: List<SelectOption> = emptyList(),
    val variationChoices: List<SelectOption> = emptyList(),
    val rows: List<ExerciseRow> = emptyList(),
    /** The row whose menu is open. */
    val actionsFor: ActionsTarget? = null,
    val prompts: Prompts = Prompts(),
    /** A finished file that waits for the share sheet. */
    val sharedFile: String? = null,
    val defaultsHidden: Boolean = false,
) {
    val noMatches: Boolean get() = loaded && rows.isEmpty() && (query.isNotBlank() || filters.active)
}

internal class IndexedExercise(
    val row: ExerciseRow,
    val search: ExerciseSearch,
    val muscleIds: Set<String>,
    val equipmentIds: Set<String>,
    val variationIds: Set<String>,
)

internal class Choice(
    val option: SelectOption,
    val archived: Boolean,
)

/** The library prepared for filtering on every keystroke: sorted, and with the search texts folded once. */
internal class ExerciseIndex(
    val exercises: List<IndexedExercise>,
    val muscleChoices: List<Choice>,
    val equipmentChoices: List<Choice>,
    val variationChoices: List<Choice>,
    val defaultsHidden: Boolean,
)

private class SortKey(
    val movement: CollationKey,
    val variations: List<CollationKey>,
    val id: String,
) : Comparable<SortKey> {
    // By movement, then by variations, with no variation first.
    override fun compareTo(other: SortKey): Int {
        var result = movement.compareTo(other.movement)
        var index = 0
        while (result == 0 && index < variations.size && index < other.variations.size) {
            result = variations[index].compareTo(other.variations[index])
            index++
        }
        if (result == 0) result = variations.size - other.variations.size
        return if (result == 0) id.compareTo(other.id) else result
    }
}

/** [perOption] gives one entry for each equipment option, covering only that one, and none without an option. */
internal fun indexLibrary(
    library: ExerciseLibrary,
    collator: Collator = Collator.getInstance(),
    perOption: Boolean = false,
): ExerciseIndex {
    fun choices(all: List<Triple<String, String, Boolean>>) =
        all
            .sortedBy { collator.getCollationKey(it.second) }
            .map { (id, name, archived) -> Choice(SelectOption(id, name), archived) }

    fun sortKey(exercise: Exercise) =
        SortKey(
            collator.getCollationKey(exercise.movement),
            exercise.variations.map { collator.getCollationKey(it.name) },
            exercise.id,
        )
    return ExerciseIndex(
        exercises =
            library.exercises.sortedBy(::sortKey).flatMap { exercise ->
                if (perOption) exercise.options.map { indexed(exercise, it) } else listOf(indexed(exercise))
            },
        muscleChoices = choices(library.muscleGroups.map { Triple(it.id, it.name, it.archived) }),
        equipmentChoices = choices(library.equipment.map { Triple(it.id, it.name, it.archived) }),
        variationChoices = choices(library.variations.map { Triple(it.id, it.name, it.archived) }),
        defaultsHidden = !library.showsDefaultExercises,
    )
}

private fun indexed(
    exercise: Exercise,
    option: ExerciseOption? = null,
): IndexedExercise {
    val options = option?.let(::listOf) ?: exercise.options
    val equipment = options.map { it.equipmentName }.distinct()
    return IndexedExercise(
        row =
            ExerciseRow(
                id = exercise.id,
                name = option?.name ?: exercise.name,
                icon = exercise.icon,
                muscles = exercise.muscles.map { it.name },
                // An option's name shows its equipment already.
                equipment = if (option == null) equipment else emptyList(),
                incomplete = exercise.incomplete,
                unsupported = exercise.unsupported,
                archived = exercise.archived,
                optionId = option?.id,
            ),
        search =
            ExerciseSearch(
                nameParts = exercise.variations.map { it.name } + equipment + exercise.movement,
                alternateNames = exercise.alternateNames,
            ),
        muscleIds = exercise.muscles.mapTo(mutableSetOf()) { it.id },
        equipmentIds = options.mapTo(mutableSetOf()) { it.equipmentId },
        variationIds = exercise.variations.mapTo(mutableSetOf()) { it.id },
    )
}

internal fun ExerciseIndex.matching(
    query: String,
    filters: ExerciseFilters,
): ExercisesUiState {
    fun List<Choice>.offered() = filter { filters.showArchived || !it.archived }.map { it.option }
    val muscles = muscleChoices.offered()
    val equipment = equipmentChoices.offered()
    val variations = variationChoices.offered()

    // A chosen item that is not offered any more, such as a deleted one, must not hide everything unseen.
    fun Set<String>.stillOffered(choices: List<SelectOption>) =
        if (isEmpty()) this else choices.mapNotNullTo(mutableSetOf()) { choice -> choice.id.takeIf { it in this } }
    val muscleIds = filters.muscleIds.stillOffered(muscles)
    val equipmentIds = filters.equipmentIds.stillOffered(equipment)
    val variationIds = filters.variationIds.stillOffered(variations)
    val words = searchWords(query)

    val chosen =
        filters.copy(muscleIds = muscleIds, equipmentIds = equipmentIds, variationIds = variationIds)
    return ExercisesUiState(
        loaded = true,
        query = query,
        filters = chosen,
        muscleChoices = muscles,
        equipmentChoices = equipment,
        variationChoices = variations,
        rows = exercises.mapNotNull { it.rowIfMatching(words, chosen) },
        defaultsHidden = defaultsHidden,
    )
}

/** The row to show, or `null` when the filters or the search leave the exercise out. */
private fun IndexedExercise.rowIfMatching(
    words: List<String>,
    filters: ExerciseFilters,
): ExerciseRow? {
    fun matches(
        selected: Set<String>,
        ids: Set<String>,
    ) = selected.isEmpty() || selected.any { it in ids }

    val kept =
        (filters.showArchived || !row.archived) &&
            matches(filters.muscleIds, muscleIds) &&
            matches(filters.equipmentIds, equipmentIds) &&
            matches(filters.variationIds, variationIds)
    val found = if (kept) search.match(words) else null
    return when {
        found == null -> null
        found.alternateNames.isEmpty() -> row
        else -> row.copy(alsoKnownAs = found.alternateNames.joinToString(", "))
    }
}
