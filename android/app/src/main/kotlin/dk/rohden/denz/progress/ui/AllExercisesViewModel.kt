package dk.rohden.denz.progress.ui

import android.database.sqlite.SQLiteException
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.progress.ProgressRepository
import dk.rohden.denz.data.progress.TrainedHistory
import dk.rohden.denz.designsystem.SelectOption
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.exercise.ExerciseSearch
import dk.rohden.denz.domain.exercise.searchWords
import dk.rohden.denz.domain.records.RecordKey
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.text.Collator
import java.time.LocalDate
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext

private const val STOP_MILLIS = 5_000L

@Immutable
data class HistoryRow(
    val key: RecordKey,
    /** Null when the exercise is not known on this device. */
    val name: String?,
    val lastTrained: LocalDate,
    /** The alternate names that the search text was found in, when the name itself did not match. */
    val alsoKnownAs: String? = null,
)

/** Several choices within a kind widen it; the kinds narrow each other. */
@Immutable
data class HistoryFilters(
    val muscleIds: Set<String> = emptySet(),
    val equipmentIds: Set<String> = emptySet(),
) {
    val active: Boolean get() = muscleIds.isNotEmpty() || equipmentIds.isNotEmpty()
}

@Immutable
data class AllExercisesUiState(
    val loaded: Boolean = false,
    /** False while older workouts are still being read. */
    val complete: Boolean = false,
    val query: String = "",
    val filters: HistoryFilters = HistoryFilters(),
    val muscleChoices: List<SelectOption> = emptyList(),
    val equipmentChoices: List<SelectOption> = emptyList(),
    val rows: List<HistoryRow> = emptyList(),
    /** The exercise whose trend is shown. */
    val selected: RecordKey? = null,
) {
    private val narrowed: Boolean get() = query.isNotBlank() || filters.active

    val noMatches: Boolean get() = complete && rows.isEmpty() && narrowed
    val noHistory: Boolean get() = complete && rows.isEmpty() && !narrowed
}

@HiltViewModel
class AllExercisesViewModel internal constructor(
    private val savedState: SavedStateHandle,
    history: Flow<TrainedHistory>,
    computation: CoroutineContext,
) : ViewModel() {
    @Inject
    constructor(
        savedState: SavedStateHandle,
        repository: ProgressRepository,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
    ) : this(savedState, repository.observeHistory(), dispatcher.limitedParallelism(1))

    private val query = savedState.getStateFlow(QUERY, "")
    private val filters =
        combine(
            savedState.getStateFlow(MUSCLES, emptyList<String>()),
            savedState.getStateFlow(EQUIPMENT, emptyList<String>()),
        ) { muscles, equipment -> HistoryFilters(muscles.toSet(), equipment.toSet()) }
    private val selected =
        combine(
            savedState.getStateFlow<String?>(EXERCISE, null),
            savedState.getStateFlow<String?>(OPTION, null),
        ) { exercise, option -> exercise?.let { RecordKey(it, option) } }

    val uiState: StateFlow<AllExercisesUiState> =
        combine(history.map(::indexed), query, filters, selected, ::matching)
            // The last state stays.
            .catch { if (it !is SQLiteException) throw it }
            .distinctUntilChanged()
            .flowOn(computation)
            .conflate()
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(STOP_MILLIS),
                AllExercisesUiState(query = query.value),
            )

    fun onQueryChange(text: String) {
        savedState[QUERY] = text
    }

    fun onFiltersChange(filters: HistoryFilters) {
        savedState[MUSCLES] = ArrayList(filters.muscleIds)
        savedState[EQUIPMENT] = ArrayList(filters.equipmentIds)
    }

    fun select(key: RecordKey?) {
        savedState[EXERCISE] = key?.exerciseId
        savedState[OPTION] = key?.optionId
    }

    private class Indexed(
        val row: HistoryRow,
        val search: ExerciseSearch,
        val muscleIds: Set<String>,
        val equipmentId: String?,
    )

    private class Index(
        val exercises: List<Indexed>,
        val muscleChoices: List<SelectOption>,
        val equipmentChoices: List<SelectOption>,
        val complete: Boolean,
    )

    private fun indexed(history: TrainedHistory): Index {
        val collator = Collator.getInstance()

        fun choices(all: List<SelectOption>) = all.distinctBy { it.id }.sortedBy { collator.getCollationKey(it.label) }
        return Index(
            exercises =
                history.exercises.map { exercise ->
                    Indexed(
                        HistoryRow(exercise.key, exercise.name, exercise.lastTrained),
                        ExerciseSearch(exercise.nameParts, exercise.alternateNames),
                        exercise.muscles.mapTo(mutableSetOf()) { it.id },
                        exercise.equipment?.id,
                    )
                },
            muscleChoices =
                choices(history.exercises.flatMap { it.muscles }.map { SelectOption(it.id, it.name) }),
            equipmentChoices =
                choices(history.exercises.mapNotNull { it.equipment }.map { SelectOption(it.id, it.name) }),
            complete = history.complete,
        )
    }

    private fun matching(
        index: Index,
        query: String,
        filters: HistoryFilters,
        selected: RecordKey?,
    ): AllExercisesUiState {
        // A chosen item that is not offered any more must not hide everything unseen.
        fun Set<String>.stillOffered(choices: List<SelectOption>) =
            if (isEmpty() || !index.complete) {
                this
            } else {
                choices.mapNotNullTo(mutableSetOf()) { choice -> choice.id.takeIf { it in this } }
            }
        val chosen =
            HistoryFilters(
                filters.muscleIds.stillOffered(index.muscleChoices),
                filters.equipmentIds.stillOffered(index.equipmentChoices),
            )
        val words = searchWords(query)
        return AllExercisesUiState(
            loaded = true,
            complete = index.complete,
            query = query,
            filters = chosen,
            muscleChoices = index.muscleChoices,
            equipmentChoices = index.equipmentChoices,
            rows = index.exercises.mapNotNull { it.rowIfMatching(words, chosen) },
            selected = selected,
        )
    }

    private fun Indexed.rowIfMatching(
        words: List<String>,
        filters: HistoryFilters,
    ): HistoryRow? {
        val kept =
            (filters.muscleIds.isEmpty() || filters.muscleIds.any { it in muscleIds }) &&
                (filters.equipmentIds.isEmpty() || equipmentId in filters.equipmentIds)
        // An unknown exercise has no name to search, so only an empty search keeps it.
        val found = if (kept) search.match(words) else null
        return found?.let { match ->
            val names = match.alternateNames.joinToString(", ")
            if (names.isEmpty()) row else row.copy(alsoKnownAs = names)
        }
    }

    private companion object {
        const val QUERY = "query"
        const val MUSCLES = "muscles"
        const val EQUIPMENT = "equipment"
        const val EXERCISE = "selectedExercise"
        const val OPTION = "selectedOption"
    }
}
