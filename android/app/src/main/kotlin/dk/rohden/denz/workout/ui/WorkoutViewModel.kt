package dk.rohden.denz.workout.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.data.workout.ClosedWorkouts
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.CurrentRules
import dk.rohden.denz.domain.workout.EditValues
import dk.rohden.denz.domain.workout.PrefillRules
import dk.rohden.denz.domain.workout.Rename
import dk.rohden.denz.domain.workout.RequiredValues
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SkipExercise
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutEdit
import dk.rohden.denz.domain.workout.with
import dk.rohden.denz.sync.data.UndoPeriod
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

private const val STOP_TIMEOUT_MILLIS = 5_000L

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutViewModel
    @Inject
    constructor(
        savedState: SavedStateHandle,
        private val store: ActiveWorkoutStore,
        private val closedWorkouts: ClosedWorkouts,
        private val undoPeriod: UndoPeriod,
        exercises: ExerciseRepository,
        programs: ProgramRepository,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        private val workoutId: String = checkNotNull(savedState["workoutId"])
        private val drafts = MutableStateFlow<Map<DraftKey, SetDraft>>(emptyMap())

        /** What takes the last SET DONE back, while that is on offer. */
        private val lastSet = MutableStateFlow<WorkoutEdit?>(null)
        private var undoOffer: Job? = null

        @Volatile
        private var finished = false

        private val workout =
            combine(flow { emit(store.ensureLoaded()) }, store.workout) { _, active ->
                active?.takeIf { it.id == workoutId }
            }
        private val library =
            workout
                .map { current -> current?.exercises.orEmpty().mapTo(mutableSetOf()) { it.exerciseId } }
                .distinctUntilChanged()
                .flatMapLatest { exercises.observeByIds(it) }
        private var lastShown = WorkoutUiState()

        val uiState: StateFlow<WorkoutUiState> =
            combine(workout, library, programs.observeUnits(), drafts, lastSet) { current, known, units, drafts, undo ->
                // What was last shown stays while the screen is leaving.
                lastShown =
                    if (current == null) {
                        lastShown.copy(loaded = true, gone = true, finished = finished)
                    } else {
                        workoutUiState(current, known, units, drafts).copy(canUndoSet = undo != null)
                    }
                lastShown
            }.flowOn(dispatcher)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), WorkoutUiState())

        /** Completes the set the button showed; a second tap before the screen moved on does nothing. */
        fun setDone(setId: String) {
            val current = active() ?: return
            val edit = completion(current, setId) ?: return
            val inverse = edit.inverse(current)
            store.apply(edit)
            clearDrafts(setId)
            offerUndo(inverse)
        }

        private fun completion(
            current: Workout,
            setId: String,
        ): CompleteSet? {
            val entry = CurrentRules.currentExercise(current)?.takeUnless { it.readOnly }
            val set = CurrentRules.currentSet(current)?.takeIf { it.id == setId }
            if (entry == null || set == null) return null
            val values = shownValues(entry, set, PrefillRules.prefill(entry), drafts.value)
            return CompleteSet(set.id, values).takeIf { RequiredValues.missing(entry, values).isEmpty() }
        }

        fun undoSet() {
            val inverse = lastSet.value ?: return
            undoOffer?.cancel()
            lastSet.value = null
            store.apply(inverse)
        }

        /** A valid value is stored at once, an invalid one never, and an empty one removes what was entered. */
        fun type(
            setId: String,
            field: SetField,
            text: String,
            locale: Locale,
        ) {
            val units = uiState.value.takeIf { it.loaded }?.units ?: return
            val set = active()?.set(setId) ?: return
            val key = DraftKey(setId, field)
            when (val input = parseSetInput(field, text, units, locale)) {
                is SetInput.Invalid -> {
                    drafts.update { it + (key to SetDraft(text, input.error)) }
                }

                is SetInput.Valid -> {
                    drafts.update { if (input.value == null) it + (key to SetDraft(text)) else it - key }
                    // A completed set keeps every value it needs.
                    if (input.value != null || set.status == SetStatus.Known.PENDING) {
                        store.apply(EditValues(setId, set.values.with(field, input.value)))
                    }
                }
            }
        }

        /** Forgets what was typed but not stored, so that the fields show the stored values again. */
        fun clearDrafts(setId: String) = drafts.update { typed -> typed.filterKeys { it.setId != setId } }

        fun skipExercise(exerciseEntryId: String) = store.apply(SkipExercise(exerciseEntryId))

        fun rename(name: String) = store.apply(Rename(name))

        fun finish() {
            if (active() == null) return
            finished = true
            closedWorkouts.finish()
        }

        fun discard() {
            if (active() == null) return
            closedWorkouts.discard()
        }

        private fun active(): Workout? = store.workout.value?.takeIf { it.id == workoutId }

        private fun offerUndo(inverse: WorkoutEdit) {
            undoOffer?.cancel()
            lastSet.value = inverse
            undoOffer =
                viewModelScope.launch {
                    delay(undoPeriod.current().toMillis())
                    lastSet.value = null
                }
        }
    }
