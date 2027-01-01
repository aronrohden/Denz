package dk.rohden.denz.workout.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.data.records.RecordsRepository
import dk.rohden.denz.data.timer.RestTimerController
import dk.rohden.denz.data.workout.ActiveWorkoutStore
import dk.rohden.denz.data.workout.ClosedWorkouts
import dk.rohden.denz.data.workout.HistoryReader
import dk.rohden.denz.data.workout.MachineNoteRepository
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.records.recordKey
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.CurrentRules
import dk.rohden.denz.domain.workout.Rename
import dk.rohden.denz.domain.workout.RequiredValues
import dk.rohden.denz.domain.workout.SetGym
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutEdit
import dk.rohden.denz.domain.workout.historyKey
import dk.rohden.denz.notifications.NotificationPermission
import dk.rohden.denz.notifications.pinned.SessionInteractions
import dk.rohden.denz.records.ui.updatingPercent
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
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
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
        gymReader: WorkoutGymReader,
        historyReader: HistoryReader,
        recordsRepository: RecordsRepository,
        recoveryReader: WorkoutRecoveryReader,
        machineNoteRepository: MachineNoteRepository,
        devicePreferences: DevicePreferencesRepository,
        val rest: RestTimerController,
        val notificationPermission: NotificationPermission,
        private val interactions: SessionInteractions,
        ids: IdGenerator,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        private val workoutId: String = checkNotNull(savedState["workoutId"])

        /** Each edit the user makes on this screen goes through here. */
        private val edit: (WorkoutEdit) -> Unit = {
            interactions.signal()
            store.apply(it)
        }

        /** What takes the last SET DONE back, while that is on offer. */
        private val lastSet = MutableStateFlow<WorkoutEdit?>(null)
        private var undoOffer: Job? = null

        @Volatile
        private var finished = false

        /** What the screen was last built with, which a tap steps by. */
        @Volatile
        private var reference = WorkoutReference()

        // Read only once loaded, so that a restored screen never takes "not read yet" for "gone".
        private val workout =
            flow {
                store.ensureLoaded()
                emitAll(store.workout.map { active -> active?.takeIf { it.id == workoutId } })
            }
        private val library =
            workout
                .map { current -> current?.exercises.orEmpty().mapTo(mutableSetOf()) { it.exerciseId } }
                .distinctUntilChanged()
                .flatMapLatest { exercises.observeByIds(it) }
        private val equipment =
            combine(workout, library) { current, known -> current?.gymId to equipmentIds(current, known) }
                .distinctUntilChanged()
                .flatMapLatest { (gymId, ids) -> gymReader.observeEquipment(gymId, ids) }
                // Logging does not wait for the gym.
                .onStart { emit(emptyMap()) }
        private val history =
            workout
                .map { current -> current?.exercises.orEmpty().mapTo(mutableSetOf()) { it.historyKey } }
                .distinctUntilChanged()
                .flatMapLatest { historyReader.observe(it, workoutId) }
                // Nor for the history.
                .onStart { emit(emptyMap()) }
        private val records =
            workout
                .map { current -> current?.exercises.orEmpty().mapTo(mutableSetOf()) { it.recordKey } }
                .distinctUntilChanged()
                .flatMapLatest { recordsRepository.observeTimelines(it) }
                // Nor for the records.
                .onStart { emit(emptyMap()) }
        private val machineNotes =
            combine(workout, gymReader.observeGyms()) { current, gyms ->
                val gymId = current?.gymId ?: gyms.firstOrNull { it.isDefault }?.id
                gymId to current?.exercises.orEmpty().mapTo(mutableSetOf()) { it.exerciseId }
            }.distinctUntilChanged()
                .flatMapLatest { (gymId, ids) ->
                    if (gymId == null) {
                        flowOf(null)
                    } else {
                        machineNoteRepository.observe(gymId, ids).map { MachineNotes(gymId, it) }
                    }
                }.onStart { emit(null) }
        private val recovery =
            recoveryReader
                .observe(workout)
                // Nor for the recovery check.
                .onStart { emit(emptyMap()) }
        private val references =
            combine(
                combine(
                    library,
                    programs.observeUnits(),
                    gymReader.observeGyms(),
                    equipment,
                    history,
                    ::WorkoutReference,
                ),
                recovery,
                machineNotes,
                devicePreferences.observe(),
                records,
            ) { known, warnings, notes, device, timelines ->
                known.copy(
                    timelines = timelines,
                    recovery = warnings,
                    machineNotes = notes,
                    device = device,
                )
            }
        private var lastShown = WorkoutUiState()
        private val updatingRecords = recordsRepository.status.updatingPercent()

        /** The values of the sets as the user types and steps them. */
        val values = ValueEditor(savedState, viewModelScope, store, edit, programs, ::active) { reference }

        val changes =
            ExerciseChanges(viewModelScope, edit, exercises, ids, dispatcher, values, ::active) { reference }

        val order = ExerciseOrder(edit, values, ::active)

        val notes = NoteEditor(edit, machineNoteRepository, ::active) { reference }

        val celebration = NewRecordCelebration()

        val uiState: StateFlow<WorkoutUiState> =
            combine(
                workout,
                references,
                values.drafts,
                combine(lastSet, celebration.fresh, ::Pair),
                changes.offered.change,
            ) { current, known, drafts, (undo, completed), change ->
                reference = known
                // What was last shown stays while the screen is leaving.
                lastShown =
                    if (current == null) {
                        lastShown.copy(loaded = true, gone = true, finished = finished)
                    } else {
                        val shown = workoutUiState(current, known, drafts)
                        shown.copy(
                            pbCelebration = completed?.let { celebration.of(it, current, known, shown) },
                            canUndoSet = undo != null,
                            undo = change?.prompt,
                            keepScreenOn = known.device.keepScreenOnDuringWorkouts,
                            setDoneHaptics = known.device.setDoneHaptics,
                        )
                    }
                lastShown
            }.combine(
                rest.stateOnceRestored,
            ) { shown, timer -> shown.withRest(timer?.takeIf { it.workoutId == workoutId }) }
                .combine(updatingRecords) { shown, percent -> shown.copy(updatingRecords = percent) }
                .flowOn(dispatcher)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), WorkoutUiState())

        private val onScreen = MutableStateFlow(false)

        init {
            // The Undo of a set logged from the card, offered once the screen shows it.
            viewModelScope.launch {
                combine(onScreen, interactions.pendingUndo) { shown, _ -> shown }
                    .collect { shown -> if (shown) interactions.takeUndo(workoutId)?.let(::offerUndo) }
            }
        }

        fun opened() {
            onScreen.value = true
            interactions.signal()
        }

        fun hidden() {
            onScreen.value = false
            celebration.clear()
            values.flush()
        }

        /** Completes the set the button showed; a second tap before the screen moved on does nothing and is false. */
        fun setDone(setId: String): Boolean {
            values.flush()
            val current = active()
            val completed = current?.let { completion(it, setId) } ?: return false
            val inverse = completed.inverse(current)
            // Before the edit, so that the completed set and its celebration are shown together.
            celebration.setDone(setId)
            edit(completed)
            values.clearDrafts(setId)
            current.entryOfSet(setId)?.let { changes.offered.onSetCompleted(it.id) }
            offerUndo(inverse)
            return true
        }

        private fun completion(
            current: Workout,
            setId: String,
        ): CompleteSet? {
            val entry = CurrentRules.currentExercise(current)?.takeUnless { it.readOnly }
            val set = CurrentRules.currentSet(current)?.takeIf { it.id == setId }
            if (entry == null || set == null) return null
            val shown = shownValues(entry, set, reference.prefill(entry), values.drafts.value)
            return CompleteSet(set.id, shown).takeIf { RequiredValues.missing(entry, shown).isEmpty() }
        }

        fun undoSet() {
            val inverse = lastSet.value ?: return
            undoOffer?.cancel()
            lastSet.value = null
            celebration.clear()
            edit(inverse)
        }

        fun setGym(gymId: String) {
            val gym = reference.gyms.firstOrNull { it.id == gymId } ?: return
            values.flush()
            if (active() != null) edit(SetGym(gym.id, gym.name))
        }

        fun rename(name: String) {
            if (active() != null) edit(Rename(name))
        }

        fun finish() {
            values.flush()
            if (active() == null) return
            finished = true
            closedWorkouts.finish()
        }

        fun discard() {
            values.flush()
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

private fun equipmentIds(
    workout: Workout?,
    library: List<Exercise>,
): Set<String> {
    val used = workout?.exercises.orEmpty().mapTo(mutableSetOf()) { it.exerciseId }
    return library
        .filter { it.id in used }
        .flatMapTo(mutableSetOf()) { exercise -> exercise.options.map { it.equipmentId } }
}
