package dk.rohden.denz.workout.ui

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.data.records.RecomputeStatus
import dk.rohden.denz.data.records.RecordsRepository
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.AddExercise
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.EditValues
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WORKOUT_START
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.testing.GatedDispatcher
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import dk.rohden.denz.testing.storeFinishedWorkout
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.util.Locale

private const val EXERCISE = "exercise"
private const val OPTION = "option"
private const val SHOW_AFTER_MILLIS = 300L

/** The records shown for exercises of each tracking type, and for those this version cannot read. */
@RunWith(RobolectricTestRunner::class)
class WorkoutRecordsViewModelTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)
    private lateinit var viewModel: WorkoutViewModel
    private var earlier = 0

    @Before
    fun setUp() {
        data.seed()
        data.useWeightUnit(WeightUnit.KG)
    }

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun exercise(
        trackingType: TrackingType.Known,
        id: String = EXERCISE,
        option: NewOption? = null,
    ) {
        data.exerciseRepository.saveMovement(
            id,
            id,
            NewExercise(
                muscleIds = listOf(defaultId("chest")),
                trackingType = trackingType,
                options = listOfNotNull(option),
            ),
        )
        data.awaitWrites()
    }

    private fun entry(
        trackingType: TrackingType,
        sets: List<WorkoutSet>,
        id: String = EXERCISE,
        optionId: String? = null,
        convention: WeightConvention = WeightConvention.fromCode(WorkoutExercise.NO_CODE),
        position: Int = 0,
    ) = WorkoutExercise(
        id = "$id-entry",
        position = position,
        exerciseId = id,
        optionId = optionId,
        plannedOptionId = optionId,
        blockId = null,
        trackingType = trackingType,
        convention = convention,
        sets = sets,
    )

    /** An earlier finished workout with one set for each of [values]; each is later than the one before it. */
    private fun performed(
        trackingType: TrackingType,
        vararg values: SetValues,
        id: String = EXERCISE,
        optionId: String? = null,
        convention: WeightConvention = WeightConvention.fromCode(WorkoutExercise.NO_CODE),
    ) {
        val workoutId = "earlier-${++earlier}"
        val sets =
            values.mapIndexed { index, set ->
                WorkoutSet("$workoutId-$index", index, SetKind.Known.WORKING, SetStatus.Known.COMPLETED, set)
            }
        val entry = entry(trackingType, sets, id, optionId, convention).copy(id = "$workoutId-entry")
        data.storeFinishedWorkout(workoutId, WORKOUT_START.minus(Duration.ofDays(30L - earlier)), entry)
    }

    private fun start(
        vararg entries: WorkoutExercise,
        records: RecordsRepository = workouts.records(),
        dispatcher: CoroutineDispatcher = Dispatchers.Main,
    ) {
        val workoutId = checkNotNull(workouts.await { workouts.starter.startQuick() })
        entries.forEach { workouts.store.apply(AddExercise(it)) }
        viewModel = workouts.workoutViewModel(workoutId, records, dispatcher)
    }

    private fun pending(id: String = EXERCISE) = listOf(WorkoutSet("$id-pending", 0, SetKind.Known.WORKING))

    private fun shown() =
        viewModel.uiState.value.exercises
            .firstOrNull()
            ?.sets
            ?.firstOrNull()
            ?.references
            ?.pb

    /** The PB of the first set of an exercise of [trackingType] without equipment, done before with [values]. */
    private fun records(
        trackingType: TrackingType.Known,
        vararg values: SetValues,
    ): Pair<Pair<RecordType, RecordValue>?, List<Pair<RecordType, RecordValue>>> {
        exercise(trackingType)
        performed(trackingType, *values)
        start(entry(trackingType, pending()))
        harness.awaitTrue { shown() != null }
        val records = checkNotNull(shown())
        return records.main?.let { it.type to it.value } to records.all.map { it.type to it.value }
    }

    @Test
    fun aRepsExerciseShowsTheMostReps() {
        val (main, all) = records(TrackingType.Known.REPS, SetValues(reps = 20), SetValues(reps = 30))

        assertThat(main).isEqualTo(RecordType.MOST_REPS to RecordValue(reps = 30))
        assertThat(all).containsExactly(RecordType.MOST_REPS to RecordValue(reps = 30))
    }

    @Test
    fun aDurationExerciseShowsTheLongestDuration() {
        val (main, _) =
            records(TrackingType.Known.DURATION, SetValues(durationSeconds = 130.0), SetValues(durationSeconds = 105.0))

        assertThat(main).isEqualTo(RecordType.LONGEST_DURATION to RecordValue(durationSeconds = 130.0))
    }

    @Test
    fun aDistanceExerciseShowsTheLongestDistance() {
        val (main, _) =
            records(TrackingType.Known.DISTANCE, SetValues(distanceM = 3_000.0), SetValues(distanceM = 4_200.0))

        assertThat(main).isEqualTo(RecordType.LONGEST_DISTANCE to RecordValue(distanceM = 4_200.0))
    }

    @Test
    fun aRunShowsTheLongestDistanceAndListsTheFastestPaceToo() {
        val (main, all) =
            records(
                TrackingType.Known.DISTANCE_DURATION,
                SetValues(distanceM = 10_000.0, durationSeconds = 3_300.0),
                SetValues(distanceM = 5_000.0, durationSeconds = 1_500.0),
            )

        val longest = RecordType.LONGEST_DISTANCE to RecordValue(distanceM = 10_000.0)
        assertThat(main).isEqualTo(longest)
        assertThat(all).containsExactly(
            longest,
            RecordType.FASTEST_PACE to RecordValue(durationSeconds = 1_500.0, distanceM = 5_000.0),
        )
    }

    @Test
    fun aCarryShowsTheHeaviestWeightWithItsDistance() {
        val (main, _) =
            records(
                TrackingType.Known.WEIGHT_DISTANCE,
                SetValues(weightKg = 40.0, distanceM = 10.0),
                SetValues(weightKg = 32.0, distanceM = 30.0),
            )

        assertThat(main)
            .isEqualTo(RecordType.HEAVIEST_AT_DISTANCE to RecordValue(weightKg = 40.0, distanceM = 10.0))
    }

    @Test
    fun aSyncedUnknownTrackingTypeHasNoRecordAndOthersStillDo() {
        exercise(TrackingType.Known.REPS, id = "later")
        exercise(TrackingType.Known.REPS)
        data.update(checkNotNull(data.exerciseRow("later")).copy(trackingType = "later"))
        val unknown = TrackingType.Unknown("later")
        performed(unknown, SetValues(reps = 40), id = "later")
        performed(TrackingType.Known.REPS, SetValues(reps = 20))
        start(entry(TrackingType.Known.REPS, pending()), entry(unknown, pending("later"), id = "later", position = 1))

        harness.awaitTrue { shown() != null }
        assertThat(shown()?.main?.value).isEqualTo(RecordValue(reps = 20))

        val later =
            viewModel.uiState.value.exercises
                .single { it.id == "later-entry" }
        assertThat(later.readOnly).isTrue()
        assertThat(later.sets.map { it.references }).containsExactly(null)
    }

    /** A press done before with 80 kg × 5, now with a warm-up and two working sets of 85 kg × 5 to do. */
    private fun startPressAfterEarlierRecord() {
        exercise(TrackingType.Known.REPS_WEIGHT)
        performed(TrackingType.Known.REPS_WEIGHT, SetValues(reps = 5, weightKg = 80.0))
        val warmUp = WorkoutSet("warm-up", 0, SetKind.Known.WARMUP)
        val working = List(2) { WorkoutSet("working-$it", it + 1, SetKind.Known.WORKING) }
        start(entry(TrackingType.Known.REPS_WEIGHT, listOf(warmUp) + working))
        harness.awaitTrue { set("working-0")?.references?.pb != null }
    }

    private fun set(id: String) =
        viewModel.uiState.value.exercises
            .flatMap { it.sets }
            .firstOrNull { it.id == id }

    private fun beaten(id: String) =
        set(id)
            ?.references
            ?.beaten
            .orEmpty()
            .map { it.type }

    private fun complete(
        id: String,
        weightKg: Double = 85.0,
    ) {
        workouts.store.apply(CompleteSet(id, SetValues(reps = 5, weightKg = weightKg)))
        harness.awaitTrue { set(id)?.status == SetProgress.COMPLETED }
    }

    private fun setDone(
        id: String,
        weightKg: Int = 85,
    ) {
        harness.awaitTrue { set(id)?.status == SetProgress.CURRENT }
        viewModel.values.type(id, SetField.REPS, "5", Locale.US)
        viewModel.values.type(id, SetField.WEIGHT, "$weightKg", Locale.US)
        assertThat(viewModel.setDone(id)).isTrue()
        harness.awaitTrue { set(id)?.status == SetProgress.COMPLETED }
    }

    @Test
    fun aWarmUpThatBeatsTheRecordHasNoBadge() {
        startPressAfterEarlierRecord()

        complete("warm-up")

        assertThat(beaten("warm-up")).isEmpty()
        assertThat(viewModel.uiState.value.pbCelebration).isNull()
    }

    @Test
    fun aSetCompletedOutsideTheScreenHasTheBadgeAndNoCelebration() {
        startPressAfterEarlierRecord()
        complete("warm-up")

        complete("working-0")

        assertThat(beaten("working-0")).containsExactly(RecordType.HEAVIEST, RecordType.E1RM)
        assertThat(viewModel.uiState.value.pbCelebration).isNull()
    }

    @Test
    fun aRecordSetWithSetDoneIsCelebratedUntilShown() {
        startPressAfterEarlierRecord()
        complete("warm-up")

        setDone("working-0")

        val celebration = checkNotNull(viewModel.uiState.value.pbCelebration)
        assertThat(celebration.setId).isEqualTo("working-0")
        assertThat(celebration.record.type).isEqualTo(RecordType.HEAVIEST)

        viewModel.celebration.shown(celebration.id)

        harness.awaitTrue { viewModel.uiState.value.pbCelebration == null }
        assertThat(beaten("working-0")).containsExactly(RecordType.HEAVIEST, RecordType.E1RM)
    }

    @Test
    fun aCelebrationNotShownBeforeTheScreenIsHiddenNeverPlays() {
        startPressAfterEarlierRecord()
        complete("warm-up")
        setDone("working-0")
        harness.awaitTrue { viewModel.uiState.value.pbCelebration != null }

        viewModel.hidden()

        harness.awaitTrue { viewModel.uiState.value.pbCelebration == null }
        assertThat(beaten("working-0")).containsExactly(RecordType.HEAVIEST, RecordType.E1RM)
    }

    @Test
    fun aSetThatOnlyALaterEditMakesARecordIsNotCelebrated() {
        startPressAfterEarlierRecord()
        complete("warm-up")
        setDone("working-0", weightKg = 70)

        workouts.store.apply(EditValues("working-0", SetValues(reps = 5, weightKg = 90.0)))

        harness.awaitTrue {
            set("working-0")
                ?.references
                ?.beaten
                ?.firstOrNull()
                ?.value
                ?.weightKg == 90.0
        }
        assertThat(viewModel.uiState.value.pbCelebration).isNull()
    }

    @Test
    fun aSetThatBecomesARecordOnlyAfterSetDoneIsNotCelebrated() {
        startPressAfterEarlierRecord()
        performed(TrackingType.Known.REPS_WEIGHT, SetValues(reps = 5, weightKg = 100.0))
        harness.awaitTrue {
            set("working-0")
                ?.references
                ?.pb
                ?.main
                ?.value
                ?.weightKg == 100.0
        }
        complete("warm-up")
        setDone("working-0")

        // As when a synced correction takes the better earlier set away.
        runBlocking {
            val log = checkNotNull(data.database.workoutDao().findIncludingDeleted("earlier-2")).log
            data.database.workoutDao().update(log.copy(deletedAt = MasterDataFixture.NOW))
        }

        harness.awaitTrue { beaten("working-0").isNotEmpty() }
        assertThat(viewModel.uiState.value.pbCelebration).isNull()
    }

    /** Nothing here signs in or reaches a network: the records come from what the device has stored. */
    @Test
    fun anOfflineSignedOutDeviceDetectsANewRecordAsTheSetIsDone() {
        startPressAfterEarlierRecord()
        complete("warm-up")

        setDone("working-0")

        assertThat(beaten("working-0")).containsExactly(RecordType.HEAVIEST, RecordType.E1RM)
    }

    @Test
    fun editingARecordSetSoThatItIsNoRecordRemovesItsBadge() {
        startPressAfterEarlierRecord()
        complete("warm-up")
        complete("working-0")

        workouts.store.apply(EditValues("working-0", SetValues(reps = 5, weightKg = 70.0)))

        harness.awaitTrue { beaten("working-0").isEmpty() }
    }

    @Test
    fun aSyncedUnknownConventionHasNoRecord() {
        val option = NewOption(OPTION, equipmentId("barbell"), WeightConvention.Known.TOTAL_INCL_BAR, 0)
        exercise(TrackingType.Known.REPS_WEIGHT, option = option)
        data.update(checkNotNull(data.optionRow(OPTION)).copy(convention = "later"))
        val unknown = WeightConvention.Unknown("later")
        performed(
            TrackingType.Known.REPS_WEIGHT,
            SetValues(reps = 5, weightKg = 80.0),
            optionId = OPTION,
            convention = unknown,
        )
        start(entry(TrackingType.Known.REPS_WEIGHT, pending(), optionId = OPTION, convention = unknown))

        harness.awaitTrue {
            viewModel.uiState.value.exercises
                .firstOrNull()
                ?.name != null
        }
        assertThat(shown()).isNull()
    }

    /** 25 weights of 5 kg apart, ten reps each, and a set still to do. */
    private fun startAfterManyWeights(convention: WeightConvention.Known) {
        val option = NewOption(OPTION, equipmentId("barbell"), convention, 0)
        exercise(TrackingType.Known.REPS_WEIGHT, option = option)
        val values = Array(25) { SetValues(reps = 10, weightKg = (it + 1) * 5.0) }
        performed(TrackingType.Known.REPS_WEIGHT, *values, optionId = OPTION, convention = convention)
        start(entry(TrackingType.Known.REPS_WEIGHT, pending(), optionId = OPTION, convention = convention))
        harness.awaitTrue { shown() != null }
    }

    private fun listedRepWeights() =
        checkNotNull(shown())
            .all
            .filter { it.type == RecordType.REPS_AT_WEIGHT }
            .map { it.value.weightKg }

    @Test
    fun theDetailsListMostRepsForTheTwentyHeaviestWeights() {
        startAfterManyWeights(WeightConvention.Known.TOTAL_INCL_BAR)

        assertThat(listedRepWeights()).isEqualTo((25 downTo 6).map { it * 5.0 })
        assertThat(checkNotNull(shown()).all.map { it.type }.filter { it != RecordType.REPS_AT_WEIGHT })
            .containsExactly(RecordType.HEAVIEST, RecordType.E1RM)
    }

    @Test
    fun aBeatenRecordBelowTheListedWeightsIsStillListedAsBeaten() {
        startAfterManyWeights(WeightConvention.Known.TOTAL_INCL_BAR)

        workouts.store.apply(CompleteSet("$EXERCISE-pending", SetValues(reps = 12, weightKg = 5.0)))

        harness.awaitTrue { beaten("$EXERCISE-pending").isNotEmpty() }
        val beaten = checkNotNull(set("$EXERCISE-pending")?.references).beaten
        assertThat(beaten.map { it.type to it.value })
            .containsExactly(RecordType.REPS_AT_WEIGHT to RecordValue(weightKg = 5.0, reps = 12))
        assertThat(listedRepWeights()).isEqualTo((25 downTo 6).map { it * 5.0 })
    }

    @Test
    fun anAssistedExerciseListsMostRepsForTheTwentyLeastAssistedWeights() {
        startAfterManyWeights(WeightConvention.Known.ASSISTED)

        assertThat(listedRepWeights()).isEqualTo((20 downTo 1).map { it * 5.0 })
    }

    private fun shownWeight() = shown()?.main?.value?.weightKg

    private fun currentWeight(id: String) =
        set(id)
            ?.references
            ?.pb
            ?.main
            ?.value
            ?.weightKg

    @Test
    fun theShownRecordChangesWhenABetterSyncedLogArrives() {
        exercise(TrackingType.Known.REPS_WEIGHT)
        performed(TrackingType.Known.REPS_WEIGHT, SetValues(reps = 5, weightKg = 80.0))
        start(entry(TrackingType.Known.REPS_WEIGHT, pending()))
        harness.awaitTrue { shownWeight() == 80.0 }

        performed(TrackingType.Known.REPS_WEIGHT, SetValues(reps = 5, weightKg = 85.0))

        harness.awaitTrue { shownWeight() == 85.0 }
    }

    @Test
    fun aNewRecordIsDetectedOffTheMainThread() {
        exercise(TrackingType.Known.REPS_WEIGHT)
        performed(TrackingType.Known.REPS_WEIGHT, SetValues(reps = 5, weightKg = 80.0))
        val gate = GatedDispatcher()
        start(entry(TrackingType.Known.REPS_WEIGHT, pending()), dispatcher = gate)
        harness.awaitTrue {
            gate.runAll()
            shownWeight() == 80.0
        }
        gate.runUntilQuiet()

        viewModel.values.type("$EXERCISE-pending", SetField.REPS, "5", Locale.US)
        viewModel.values.type("$EXERCISE-pending", SetField.WEIGHT, "85", Locale.US)
        assertThat(viewModel.setDone("$EXERCISE-pending")).isTrue()
        harness.runCurrent()

        // Applied on the main thread, while the record is still to be looked for.
        val applied = checkNotNull(workouts.store.workout.value).set("$EXERCISE-pending")
        assertThat(applied?.status).isEqualTo(SetStatus.Known.COMPLETED)
        assertThat(beaten("$EXERCISE-pending")).isEmpty()
        harness.awaitTrue {
            gate.runAll()
            beaten("$EXERCISE-pending").isNotEmpty()
        }
        assertThat(beaten("$EXERCISE-pending")).contains(RecordType.HEAVIEST)
        gate.open()
    }

    @Test
    fun aLongRecalculationKeepsThePreviousRecordShowsProgressAndDoesNotBlockLogging() {
        exercise(TrackingType.Known.REPS_WEIGHT)
        performed(
            TrackingType.Known.REPS_WEIGHT,
            SetValues(reps = 3, weightKg = 90.0),
            SetValues(reps = 5, weightKg = 80.0),
        )
        val gate = GatedDispatcher()
        val records = workouts.records(gate)
        val sets = List(2) { WorkoutSet("working-$it", it, SetKind.Known.WORKING) }
        start(entry(TrackingType.Known.REPS_WEIGHT, sets), records = records)
        harness.awaitTrue {
            gate.runAll()
            currentWeight("working-0") == 90.0
        }

        data.usePbMinReps(5)
        gate.runUntil({ records.status.value is RecomputeStatus.Running }, between = harness::runCurrent)
        harness.runCurrent()
        assertThat(viewModel.uiState.value.updatingRecords).isNull()
        harness.advanceBy(SHOW_AFTER_MILLIS)

        harness.awaitTrue { viewModel.uiState.value.updatingRecords == 0 }
        assertThat(currentWeight("working-0")).isEqualTo(90.0)
        setDone("working-0", weightKg = 70)
        assertThat(viewModel.uiState.value.updatingRecords).isEqualTo(0)
        assertThat(currentWeight("working-1")).isEqualTo(90.0)

        gate.open()
        harness.awaitTrue {
            currentWeight("working-1") == 80.0 && viewModel.uiState.value.updatingRecords == null
        }
    }
}
