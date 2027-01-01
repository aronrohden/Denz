package dk.rohden.denz.workout.ui

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.gym.GymWeights
import dk.rohden.denz.data.workout.ClosedWorkouts
import dk.rohden.denz.data.workout.HistoryReader
import dk.rohden.denz.data.workout.MachineNoteRepository
import dk.rohden.denz.data.workout.toWorkout
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.AddExercise
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.Jump
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.notifications.pinned.PinnedAction
import dk.rohden.denz.notifications.pinned.PinnedActionRequest
import dk.rohden.denz.sync.data.UndoPeriod
import dk.rohden.denz.sync.data.UndoWindow
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.util.Locale

private val DANISH = Locale.forLanguageTag("da-DK")

@RunWith(RobolectricTestRunner::class)
class WorkoutViewModelTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)
    private val store = workouts.store
    private val closed = ClosedWorkouts(store)
    private val defaultPeriod = UndoWindow(ApplicationProvider.getApplicationContext<Context>())
    private lateinit var viewModel: WorkoutViewModel
    private lateinit var workoutId: String

    private val state get() = viewModel.uiState.value

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun startPush(period: UndoPeriod = defaultPeriod) {
        val occurrence = workouts.startStrength()
        data.useWeightUnit(WeightUnit.KG)
        workoutId = checkNotNull(workouts.await { workouts.starter.startPlanned(occurrence) })
        show(period)
    }

    /** A quick workout with one added exercise of [sets] sets and no targets. */
    private fun startAdded(
        trackingType: TrackingType = TrackingType.Known.REPS_WEIGHT,
        convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
        sets: Int = 1,
    ) {
        data.seed()
        data.addChestExercise("press", "Bench press")
        data.useWeightUnit(WeightUnit.KG)
        workoutId = checkNotNull(workouts.await { workouts.starter.startQuick() })
        store.apply(
            AddExercise(
                WorkoutExercise(
                    id = "added",
                    position = 0,
                    exerciseId = "press",
                    optionId = "press-option",
                    plannedOptionId = null,
                    blockId = null,
                    trackingType = trackingType,
                    convention = convention,
                    sets = List(sets) { WorkoutSet("added-$it", it, SetKind.Known.WORKING) },
                ),
            ),
        )
        show()
    }

    private fun show(period: UndoPeriod = defaultPeriod) {
        viewModel =
            harness.register(
                "workout",
                WorkoutViewModel(
                    SavedStateHandle(mapOf("workoutId" to workoutId)),
                    store,
                    closed,
                    period,
                    data.exerciseRepository,
                    data.programRepository,
                    WorkoutGymReader(data.gymRepository, GymWeights(data.database, data.preferences, Dispatchers.Main)),
                    HistoryReader(data.database, Dispatchers.Main),
                    workouts.records(),
                    workouts.recovery(),
                    MachineNoteRepository(data.database, data.queue, data.clock),
                    workouts.device,
                    workouts.rest,
                    workouts.notificationPermission,
                    workouts.interactions,
                    data.ids,
                    Dispatchers.Main,
                ),
            )
        data.scope.launch { viewModel.uiState.collect {} }
        harness.awaitTrue { state.exercises.isNotEmpty() && state.exercises.first().name != null }
    }

    private fun setDone() {
        val primary = state.primary as PrimaryAction.SetDone
        viewModel.setDone(primary.setId)
        harness.awaitTrue { (state.primary as? PrimaryAction.SetDone)?.setId != primary.setId }
    }

    private fun currentSet() = state.exercises.flatMap { it.sets }.single { it.status == SetProgress.CURRENT }

    private fun storedSets() = checkNotNull(workouts.stored(workoutId)).toWorkout().exercises.flatMap { it.sets }

    private fun awaitStored(condition: () -> Boolean) = harness.awaitTrue(condition)

    @Test
    fun oneTapCompletesTheSetWithTheShownValuesAndMovesOn() {
        startPush()
        val first = currentSet()
        assertThat(first.values).isEqualTo(SetValues(reps = 8, weightKg = 60.0))

        setDone()

        awaitStored { storedSets()[0].status == SetStatus.Known.COMPLETED }
        assertThat(storedSets()[0].values).isEqualTo(SetValues(reps = 8, weightKg = 60.0))
        assertThat(storedSets()[0].completedAt).isNotNull()
        assertThat(currentSet().id).isEqualTo(storedSets()[1].id)
        assertThat(currentSet().number).isEqualTo(2)
    }

    private fun setDoneFromTheCard(setId: String) =
        workouts.await {
            val publisher = workouts.pinnedSession(dispatcher = Dispatchers.Main, posterDispatcher = Dispatchers.Main)
            workouts
                .pinnedActions(publisher)
                .handle(PinnedActionRequest(PinnedAction.SET_DONE, workoutId, setId = setId))
        }

    @Test
    fun aSetLoggedFromTheCardShowsAsDoneAndCanBeUndoneWhenTheScreenIsShown() {
        startPush()
        val first = currentSet().id
        setDoneFromTheCard(first)
        harness.advanceBy(defaultPeriod.current().toMillis() * 2)

        viewModel.opened()
        harness.awaitTrue { state.canUndoSet }
        viewModel.undoSet()

        awaitStored { storedSets()[0].status == SetStatus.Known.PENDING }
        assertThat(storedSets()[0].values).isEqualTo(SetValues(reps = 8, weightKg = 60.0))
        harness.awaitTrue { currentSet().id == first }
        assertThat(workouts.rest.state.value).isNull()
    }

    @Test
    fun aSetLoggedFromTheCardWhileTheScreenIsUpReplacesTheUndo() {
        startPush()
        viewModel.opened()
        setDone()
        val second = currentSet().id

        setDoneFromTheCard(second)
        harness.awaitTrue { workouts.interactions.pendingUndo.value == null }
        viewModel.undoSet()

        awaitStored { storedSets()[1].status == SetStatus.Known.PENDING }
        assertThat(storedSets()[0].status).isEqualTo(SetStatus.Known.COMPLETED)
    }

    @Test
    fun aSecondTapOnTheSameButtonDoesNothing() {
        startPush()
        val first = currentSet().id

        viewModel.setDone(first)
        viewModel.setDone(first)

        data.awaitWrites()
        assertThat(
            store.workout.value!!
                .exercises
                .first()
                .sets
                .count { it.status == SetStatus.Known.COMPLETED },
        ).isEqualTo(1)
    }

    @Test
    fun theLastSetOfAnExerciseMakesTheNextOneCurrent() {
        startPush()
        setDone()

        setDone()

        assertThat(state.currentExerciseId).isEqualTo(state.exercises[1].id)
        assertThat(currentSet().id).isEqualTo(
            state.exercises[1]
                .sets
                .first()
                .id,
        )
        assertThat(state.exercises[0].status).isEqualTo(ExerciseStatus.COMPLETED)
    }

    @Test
    fun aChangedWeightTypedWithACommaCarriesToTheNextSet() {
        startPush()

        viewModel.values.type(currentSet().id, SetField.WEIGHT, "62,5", DANISH)
        harness.awaitTrue { currentSet().values.weightKg == 62.5 }
        setDone()

        awaitStored { storedSets()[0].status == SetStatus.Known.COMPLETED }
        assertThat(storedSets()[0].values.weightKg).isEqualTo(62.5)
        assertThat(currentSet().values).isEqualTo(SetValues(reps = 8, weightKg = 62.5))
    }

    @Test
    fun setDoneWaitsForRepsAndWeightOfAnExerciseWithoutSources() {
        startAdded()

        val primary = state.primary as PrimaryAction.SetDone
        assertThat(primary.missing).isEqualTo(listOf(SetField.REPS, SetField.WEIGHT))
        viewModel.setDone(primary.setId)

        data.awaitWrites()
        assertThat(storedSets().single().status).isEqualTo(SetStatus.Known.PENDING)
    }

    @Test
    fun anInvalidValueIsNotStoredAndHoldsSetDoneBack() {
        startPush()
        val id = currentSet().id

        viewModel.values.type(id, SetField.REPS, "1500", Locale.US)

        harness.awaitTrue { currentSet().drafts.isNotEmpty() }
        assertThat((state.primary as PrimaryAction.SetDone).missing).isEqualTo(listOf(SetField.REPS))
        viewModel.setDone(id)
        data.awaitWrites()
        assertThat(storedSets()[0].status).isEqualTo(SetStatus.Known.PENDING)
        assertThat(storedSets()[0].values.reps).isNull()
    }

    @Test
    fun aBodyweightSetIsCompletedWithItsRepsAndNoWeight() {
        startAdded(convention = WeightConvention.Known.BODYWEIGHT)
        viewModel.values.type(currentSet().id, SetField.REPS, "15", Locale.US)
        harness.awaitTrue { (state.primary as PrimaryAction.SetDone).missing.isEmpty() }

        setDone()

        awaitStored { storedSets().single().status == SetStatus.Known.COMPLETED }
        assertThat(storedSets().single().values).isEqualTo(SetValues(reps = 15))
    }

    @Test
    fun aDistanceWithoutADurationWaitsForTheDuration() {
        startAdded(trackingType = TrackingType.Known.DISTANCE_DURATION)

        viewModel.values.type(currentSet().id, SetField.DISTANCE, "5", Locale.US)

        harness.awaitTrue { currentSet().values.distanceM != null }
        assertThat((state.primary as PrimaryAction.SetDone).missing).isEqualTo(listOf(SetField.DURATION))
        viewModel.values.type(currentSet().id, SetField.DURATION, "25:00", Locale.US)
        harness.awaitTrue { (state.primary as PrimaryAction.SetDone).missing.isEmpty() }
    }

    @Test
    fun anUnknownTrackingTypeIsReadOnlyAndCanBeSkipped() {
        startAdded(trackingType = TrackingType.fromCode("new"))
        val exercise = state.exercises.single()
        assertThat(exercise.readOnly).isTrue()
        assertThat(exercise.sets.single().fields).isEmpty()
        assertThat((state.primary as PrimaryAction.SetDone).readOnly).isTrue()

        viewModel.changes.skipExercise(exercise.id)

        awaitStored { storedSets().single().status == SetStatus.Known.SKIPPED }
        harness.awaitTrue { state.primary == PrimaryAction.Finish }
    }

    @Test
    fun anExerciseLeftForAnotherShowsPartialAndKeepsItsPendingSet() {
        startPush()
        setDone()

        store.apply(Jump(state.exercises[1].id))

        harness.awaitTrue { state.currentExerciseId == state.exercises[1].id }
        assertThat(state.exercises[0].status).isEqualTo(ExerciseStatus.PARTIAL)
        assertThat(state.exercises[0].sets.map { it.status })
            .isEqualTo(listOf(SetProgress.COMPLETED, SetProgress.PENDING))
    }

    @Test
    fun aCompletedSetCanBeCorrectedAndStaysCompleted() {
        startPush()
        val first = currentSet().id
        setDone()

        viewModel.values.type(first, SetField.REPS, "7", Locale.US)
        harness.settle()

        awaitStored { storedSets()[0].values.reps == 7 }
        assertThat(storedSets()[0].status).isEqualTo(SetStatus.Known.COMPLETED)
        // An empty field removes nothing a completed set needs.
        viewModel.values.type(first, SetField.REPS, "", Locale.US)
        harness.settle()
        assertThat(storedSets()[0].values.reps).isEqualTo(7)
    }

    @Test
    fun undoMakesTheSetPendingAndCurrentAgainWithTheValuesItWasLoggedWith() {
        startPush()
        val first = currentSet().id
        setDone()
        harness.awaitTrue { state.canUndoSet }

        viewModel.undoSet()

        awaitStored { storedSets()[0].status == SetStatus.Known.PENDING }
        assertThat(storedSets()[0].values).isEqualTo(SetValues(reps = 8, weightKg = 60.0))
        harness.awaitTrue { !state.canUndoSet && currentSet().id == first }
        assertThat(currentSet().values).isEqualTo(SetValues(reps = 8, weightKg = 60.0))
    }

    @Test
    fun theNextSetDoneReplacesTheUndo() {
        startPush()
        setDone()
        setDone()

        viewModel.undoSet()
        viewModel.undoSet()

        awaitStored { storedSets()[1].status == SetStatus.Known.PENDING }
        assertThat(storedSets()[0].status).isEqualTo(SetStatus.Known.COMPLETED)
    }

    @Test
    fun aScreenWhoseWorkoutIsGoneChangesNothingOfTheNextOne() {
        startAdded()
        val gym = checkNotNull(state.gym.selectedId)
        viewModel.discard()
        val next = checkNotNull(workouts.await { workouts.starter.startQuick() })
        data.awaitWrites()
        val before = checkNotNull(workouts.stored(next)).toWorkout()

        viewModel.rename("Old")
        viewModel.setGym(gym)
        viewModel.notes.write(EditedNote(NoteKind.WORKOUT), "Old note")

        data.awaitWrites()
        assertThat(store.workout.value?.name).isEqualTo(before.name)
        assertThat(checkNotNull(workouts.stored(next)).toWorkout()).isEqualTo(before)
    }

    @Test
    fun undoIsOfferedForTenSeconds() {
        assertThat(defaultPeriod.current()).isEqualTo(Duration.ofSeconds(10))
        startPush()
        setDone()
        harness.awaitTrue { state.canUndoSet }

        harness.advanceBy(9_999)
        assertThat(state.canUndoSet).isTrue()
        harness.advanceBy(1)

        harness.awaitTrue { !state.canUndoSet }
        assertThat(state.canUndoSet).isFalse()
    }

    @Test
    fun undoIsOfferedForAsLongAsTheAccessibilityTimeoutAsks() {
        startPush { Duration.ofSeconds(30) }
        setDone()
        harness.awaitTrue { state.canUndoSet }

        harness.advanceBy(29_999)
        assertThat(state.canUndoSet).isTrue()
        harness.advanceBy(1)

        harness.awaitTrue { !state.canUndoSet }
    }
}
