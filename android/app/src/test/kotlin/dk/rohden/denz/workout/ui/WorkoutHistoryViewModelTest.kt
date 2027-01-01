package dk.rohden.denz.workout.ui

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.gym.GymWeights
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.data.workout.ClosedWorkouts
import dk.rohden.denz.data.workout.HistoryReader
import dk.rohden.denz.data.workout.MachineNoteRepository
import dk.rohden.denz.data.workout.toEntity
import dk.rohden.denz.data.workout.toLogEntity
import dk.rohden.denz.data.workout.toWorkout
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.AddExercise
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WORKOUT_START
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.domain.workout.activeWorkout
import dk.rohden.denz.sync.data.UndoWindow
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import dk.rohden.denz.testing.gymEquipmentRow
import dk.rohden.denz.testing.gymRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.util.Locale

private const val BARBELL = "barbell"
private const val DUMBBELL = "dumbbell"

/** What the current exercise is compared with, suggested and prefilled from earlier workouts. */
@RunWith(RobolectricTestRunner::class)
class WorkoutHistoryViewModelTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)
    private val store = workouts.store
    private lateinit var viewModel: WorkoutViewModel
    private lateinit var workoutId: String
    private var earlier = 0

    private val state get() = viewModel.uiState.value
    private val exercise get() = state.exercises.first()

    @After
    fun close() {
        harness.close()
        data.close()
    }

    /** The press with a barbell or dumbbells, or a pull-up with an assisting machine. */
    private fun setUp() {
        data.seed()
        data.useWeightUnit(WeightUnit.KG)
        data.useDistanceUnit(DistanceUnit.KM)
        data.exerciseRepository.saveMovement(
            "lift",
            "Press",
            NewExercise(
                muscleIds = listOf(defaultId("chest")),
                options =
                    listOf(
                        NewOption(BARBELL, equipmentId(BARBELL), WeightConvention.Known.TOTAL_INCL_BAR, 0),
                        NewOption(DUMBBELL, equipmentId(DUMBBELL), WeightConvention.Known.PER_HAND, 1),
                        NewOption("machine", equipmentId("machine"), WeightConvention.Known.ASSISTED, 2),
                    ),
            ),
        )
        data.awaitWrites()
    }

    private fun done(
        reps: Int,
        kilograms: Double,
        target: Int? = null,
    ) = WorkoutSet(
        "",
        0,
        SetKind.Known.WORKING,
        SetStatus.Known.COMPLETED,
        SetValues(reps, kilograms),
        SetValues(reps = target),
    )

    private fun skipped(kind: SetKind = SetKind.Known.WORKING) = WorkoutSet("", 0, kind, SetStatus.Known.SKIPPED)

    /** An earlier finished workout; each is later than the one before it. */
    private fun performed(
        vararg sets: WorkoutSet,
        option: String = BARBELL,
    ) {
        val id = "earlier-${++earlier}"
        val entry =
            entry(option, sets.mapIndexed { index, set -> set.copy(id = "$id-$index", position = index) })
                .copy(id = "$id-entry")
        val startedAt = WORKOUT_START.minus(Duration.ofDays(30L - earlier))
        val workout = activeWorkout(entry).copy(id = id, state = WorkoutState.Known.COMPLETED, startedAt = startedAt)
        runBlocking {
            data.database.workoutDao().insert(workout.toLogEntity(startedAt))
            data.database.workoutDao().insertExercises(listOf(entry.toEntity(id, startedAt)))
            data.database.workoutDao().insertSets(entry.sets.map { it.toEntity(id, entry.id, startedAt) })
        }
    }

    private fun entry(
        option: String,
        sets: List<WorkoutSet>,
    ) = WorkoutExercise(
        id = "added",
        position = 0,
        exerciseId = "lift",
        optionId = option,
        plannedOptionId = null,
        blockId = null,
        trackingType = TrackingType.Known.REPS_WEIGHT,
        convention =
            when (option) {
                BARBELL -> WeightConvention.Known.TOTAL_INCL_BAR
                DUMBBELL -> WeightConvention.Known.PER_HAND
                else -> WeightConvention.Known.ASSISTED
            },
        sets = sets,
    )

    private fun planned(
        reps: Int = 8,
        kilograms: Double = 60.0,
        count: Int = 3,
    ) = List(count) {
        WorkoutSet("set-$it", it, SetKind.Known.WORKING, targets = SetValues(reps, kilograms))
    }

    /** A workout with the press, planned with [option] unless [plannedOption] says otherwise. */
    private fun start(
        option: String = BARBELL,
        sets: List<WorkoutSet> = planned(),
        plannedOption: String? = option,
    ) {
        workoutId = checkNotNull(workouts.await { workouts.starter.startQuick() })
        store.apply(AddExercise(entry(option, sets).copy(plannedOptionId = plannedOption)))
        viewModel =
            harness.register(
                "workout",
                WorkoutViewModel(
                    SavedStateHandle(mapOf("workoutId" to workoutId)),
                    store,
                    ClosedWorkouts(store),
                    UndoWindow(ApplicationProvider.getApplicationContext<Context>()),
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
        // The history has arrived once the exercise is either new or has something to compare with.
        harness.awaitTrue {
            state.exercises.firstOrNull()?.let { shown ->
                shown.name != null && (shown.firstTime || shown.sets.any { it.references?.last != null })
            } == true
        }
    }

    private fun currentSet() = exercise.sets.single { it.status == SetProgress.CURRENT }

    private fun awaitPb() = harness.awaitTrue { currentSet().references?.pb != null }

    private fun pbShown() =
        currentSet()
            .references
            ?.pb
            ?.main
            ?.let { it.type to it.value }

    private fun storedSets() =
        checkNotNull(workouts.stored(workoutId))
            .toWorkout()
            .exercises
            .flatMap { it.sets }

    private fun awaitSuggestion() = harness.awaitTrue { exercise.suggestion != null }

    /** The weights of the gym are known once the current set has step buttons. */
    private fun awaitGym() = harness.awaitTrue { currentSet().steps[SetField.WEIGHT]?.down != null }

    @Test
    fun aSetShowsItsTargetTheLastResultAndThePb() {
        setUp()
        performed(done(5, 70.0))
        performed(done(8, 60.0))

        start()
        awaitPb()

        assertThat(currentSet().references?.target).isEqualTo(SetValues(8, 60.0))
        assertThat(currentSet().references?.last).isEqualTo(SetValues(8, 60.0))
        assertThat(pbShown()).isEqualTo(RecordType.HEAVIEST to RecordValue(weightKg = 70.0, reps = 5))
        assertThat(
            currentSet()
                .references
                ?.pb
                ?.all
                ?.map { it.type },
        ).isEqualTo(
            listOf(RecordType.HEAVIEST, RecordType.E1RM, RecordType.REPS_AT_WEIGHT, RecordType.REPS_AT_WEIGHT),
        )
    }

    @Test
    fun withoutHistoryOnlyTheTargetIsShownAsFirstTime() {
        setUp()

        start()

        assertThat(exercise.firstTime).isTrue()
        assertThat(currentSet().references).isEqualTo(SetReferences(target = SetValues(8, 60.0)))
        // A planned combination keeps its targets.
        assertThat(currentSet().values).isEqualTo(SetValues(8, 60.0))
    }

    @Test
    fun withoutATargetTheSetStartsFromTheLastResultAndSetDoneLogsIt() {
        setUp()
        performed(done(8, 70.0), done(6, 70.0))
        start(sets = List(3) { WorkoutSet("set-$it", it, SetKind.Known.WORKING) }, plannedOption = null)

        viewModel.setDone(currentSet().id)
        harness.awaitTrue { currentSet().id == "set-1" }

        assertThat(currentSet().values).isEqualTo(SetValues(6, 70.0))
        assertThat(exercise.sets[2].references?.last).isEqualTo(SetValues(6, 70.0))
        data.awaitWrites()
        assertThat(storedSets()[0].values).isEqualTo(SetValues(8, 70.0))
    }

    @Test
    fun thePbFollowsTheUsersMinimumReps() {
        setUp()
        runBlocking(Dispatchers.IO) { data.preferences.setPbMinRepsDefault(5) }
        performed(done(3, 90.0), done(5, 80.0))

        start()
        awaitPb()

        assertThat(pbShown()).isEqualTo(RecordType.HEAVIEST to RecordValue(weightKg = 80.0, reps = 5))
    }

    @Test
    fun aLoggedValueOutOfRangeIsNeitherPbNorLastResult() {
        setUp()
        performed(done(8, 60.0))
        performed(done(5_000, 200.0))

        start()
        awaitPb()

        assertThat(pbShown()).isEqualTo(RecordType.HEAVIEST to RecordValue(weightKg = 60.0, reps = 8))
        assertThat(currentSet().references?.last).isEqualTo(SetValues(8, 60.0))
    }

    @Test
    fun anEarlierSetOfThisWorkoutCountsTowardsThePb() {
        setUp()
        performed(done(5, 80.0))
        start(sets = planned(reps = 5, kilograms = 85.0))
        awaitPb()
        assertThat(pbShown()).isEqualTo(RecordType.HEAVIEST to RecordValue(weightKg = 80.0, reps = 5))

        viewModel.setDone(currentSet().id)

        val shown = awaitState { it.currentRecord("set-1")?.weightKg == 85.0 }
        assertThat(shown.currentRecord("set-1")).isEqualTo(RecordValue(weightKg = 85.0, reps = 5))
    }

    @Test
    fun switchingEquipmentShowsThatEquipmentsRecord() {
        setUp()
        performed(done(8, 60.0))
        performed(done(10, 26.0), option = DUMBBELL)
        start()
        awaitPb()

        viewModel.changes.switchOption(exercise.id, DUMBBELL)

        val shown = awaitState { it.currentRecord("set-0")?.weightKg == 26.0 }
        assertThat(shown.currentRecord("set-0")).isEqualTo(RecordValue(weightKg = 26.0, reps = 10))
        assertThat(
            shown.exercises
                .first()
                .sets
                .first()
                .references
                ?.pb
                ?.convention,
        ).isEqualTo(WeightConvention.Known.PER_HAND)
    }

    private fun WorkoutUiState.currentRecord(setId: String) =
        exercises
            .first()
            .sets
            .firstOrNull { it.id == setId }
            ?.references
            ?.pb
            ?.main
            ?.value

    private fun awaitState(condition: (WorkoutUiState) -> Boolean): WorkoutUiState =
        workouts.await {
            var shown: WorkoutUiState? = null
            viewModel.uiState.test {
                var next = awaitItem()
                while (!condition(next)) next = awaitItem()
                shown = next
                cancelAndIgnoreRemainingEvents()
            }
            checkNotNull(shown)
        }

    @Test
    fun theSuggestionIsTheNextRealWeightAndThePrefillWaitsForTheTap() {
        setUp()
        performed(*Array(3) { done(8, 60.0, target = 8) })
        start()

        awaitSuggestion()

        assertThat(exercise.suggestion).isEqualTo(SuggestionModel(weightKg = 62.5, changeKg = 2.5))
        assertThat(currentSet().values.weightKg).isEqualTo(60.0)
    }

    @Test
    fun applyingTheSuggestionPutsItOnEveryPendingWorkingSet() {
        setUp()
        performed(*Array(3) { done(8, 60.0, target = 8) })
        val warmUp = WorkoutSet("warm-up", 0, SetKind.Known.WARMUP, SetStatus.Known.SKIPPED)
        start(sets = listOf(warmUp) + planned())
        awaitSuggestion()
        viewModel.values.type("set-1", SetField.WEIGHT, "6,2,5", Locale.US)

        viewModel.values.useSuggestion(exercise.id)

        harness.awaitTrue { exercise.sets.drop(1).all { it.values.weightKg == 62.5 && it.drafts.isEmpty() } }
        // Every pending working set now has it, so there is nothing left to suggest.
        harness.awaitTrue { exercise.suggestion == null }
        data.awaitWrites()
        assertThat(storedSets().map { it.values.weightKg }).containsExactly(null, 62.5, 62.5, 62.5)
    }

    @Test
    fun aSetSkippedLastTimeMeansNoSuggestion() {
        setUp()
        performed(done(8, 60.0, target = 8), done(8, 60.0, target = 8), skipped())

        start()
        awaitGym()

        assertThat(exercise.suggestion).isNull()
    }

    @Test
    fun aSkippedWarmUpLastTimeDoesNotStopTheSuggestion() {
        setUp()
        performed(skipped(SetKind.Known.WARMUP), done(8, 60.0, target = 8))

        start()

        awaitSuggestion()
        assertThat(exercise.suggestion?.weightKg).isEqualTo(62.5)
    }

    @Test
    fun anAssistedExerciseIsOfferedLessAssistance() {
        setUp()
        performed(*Array(3) { done(8, 30.0, target = 8) }, option = "machine")

        start(option = "machine", sets = planned(8, 30.0))
        awaitSuggestion()

        assertThat(exercise.suggestion).isEqualTo(SuggestionModel(weightKg = 25.0, changeKg = -5.0))
    }

    @Test
    fun withoutGymDetailTheDumbbellIncrementIsSuggested() {
        setUp()
        performed(done(8, 20.0, target = 8), option = DUMBBELL)

        start(option = DUMBBELL, sets = planned(8, 20.0))
        awaitSuggestion()

        assertThat(exercise.suggestion).isEqualTo(SuggestionModel(weightKg = 22.0, changeKg = 2.0))
    }

    @Test
    fun theHeaviestDumbbellOfTheGymIsNotSuggestedPast() {
        setUp()
        data.insert(gymRow("central", "Central", everythingAvailable = false))
        data.insert(
            gymEquipmentRow("central", equipmentId(DUMBBELL))
                .copy(rangeFromKg = 2.0, rangeToKg = 40.0, rangeStepKg = 2.0),
        )
        performed(done(8, 40.0, target = 8), option = DUMBBELL)
        start(option = DUMBBELL, sets = planned(8, 40.0))
        viewModel.setGym("central")

        harness.awaitTrue { state.gym.name == "Central" }
        // The name arrives before the weights, and until then those of the previous gym still show.
        harness.awaitTrue {
            val steps = currentSet().steps[SetField.WEIGHT]
            steps?.down != null && steps.up == null
        }

        assertThat(currentSet().steps[SetField.WEIGHT]?.up).isNull()
        assertThat(exercise.suggestion).isNull()
    }

    @Test
    fun switchingToEquipmentNeverDoneStartsEmpty() {
        setUp()
        performed(done(8, 60.0, target = 8))
        start()
        assertThat(exercise.firstTime).isFalse()

        viewModel.changes.switchOption(exercise.id, DUMBBELL)

        harness.awaitTrue { exercise.firstTime }
        assertThat(exercise.sets.map { it.values }).containsExactly(SetValues(), SetValues(), SetValues())
        assertThat(currentSet().references).isNull()
        assertThat(exercise.suggestion).isNull()
        assertThat((state.primary as PrimaryAction.SetDone).missing)
            .containsExactly(SetField.REPS, SetField.WEIGHT)
    }
}
