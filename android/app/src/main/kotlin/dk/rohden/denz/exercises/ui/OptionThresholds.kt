package dk.rohden.denz.exercises.ui

import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.data.masterdata.ExerciseOptionRepository
import dk.rohden.denz.domain.exercise.PB_MIN_REPS
import dk.rohden.denz.domain.exercise.parsePbDistance
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitInputResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

// A typed distance that is still to be stored: its option, and the metres, where none stands for any distance.
private const val DISTANCE_OPTION = "pbDistanceOptionId"
private const val DISTANCE_METRES = "pbDistanceMetres"

/** The PB qualifying threshold of the option whose details are open. */
class OptionThresholds internal constructor(
    private val savedState: SavedStateHandle,
    private val repository: ExerciseOptionRepository,
    private val scope: CoroutineScope,
    private val opened: () -> DraftOption?,
    private val replace: (DraftOption) -> Unit,
    private val unit: () -> DistanceUnit,
    private val changed: () -> Unit,
) {
    private var write: Job? = null

    /** No value follows the global default. */
    fun setMinReps(reps: Int?) {
        val option = opened() ?: return
        if (reps != null && reps !in PB_MIN_REPS) return
        replace(option.copy(pbMinReps = reps))
        repository.setPbMinReps(option.id, reps)
    }

    /**
     * [input] is read in the shown unit and the number format of [locale], and stored a short while after typing
     * stops. An empty input counts any distance; one that cannot be used is not stored.
     */
    fun changeDistance(
        input: String,
        locale: Locale,
    ) {
        val option = opened() ?: return
        val metres = (parsePbDistance(input, locale, unit()) as? UnitInputResult.Valid)?.canonicalValue
        write?.cancel()
        if (metres == null && input.isNotBlank()) {
            savedState[DISTANCE_OPTION] = null
        } else {
            hold(option.id, metres)
            write =
                scope.launch {
                    delay(EDIT_DEBOUNCE_MILLIS)
                    store()
                }
        }
        changed()
    }

    fun clearDistance() {
        val option = opened() ?: return
        write?.cancel()
        hold(option.id, null)
        store()
    }

    /** Stores what was typed without waiting for typing to stop. */
    fun store() {
        val id = savedState.get<String>(DISTANCE_OPTION) ?: return
        val metres = savedState.get<Double>(DISTANCE_METRES)
        savedState[DISTANCE_OPTION] = null
        opened()?.takeIf { it.id == id }?.let { replace(it.copy(pbMinDistanceM = metres)) }
        repository.setPbMinDistance(id, metres)
    }

    /** The distance of [option] as it was typed last. */
    internal fun distanceMetres(option: DraftOption): Double? =
        if (savedState.get<String>(DISTANCE_OPTION) == option.id) {
            savedState[DISTANCE_METRES]
        } else {
            option.pbMinDistanceM
        }

    private fun hold(
        optionId: String,
        metres: Double?,
    ) {
        savedState[DISTANCE_METRES] = metres
        savedState[DISTANCE_OPTION] = optionId
    }
}
