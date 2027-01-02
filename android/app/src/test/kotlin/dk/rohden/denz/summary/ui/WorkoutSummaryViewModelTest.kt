package dk.rohden.denz.summary.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.data.records.RecomputeStatus
import dk.rohden.denz.data.records.RecordsRepository
import dk.rohden.denz.data.summary.NoBodyCard
import dk.rohden.denz.data.summary.NoSessionAchievements
import dk.rohden.denz.data.summary.NoSessionGoalProgress
import dk.rohden.denz.data.summary.SessionAchievement
import dk.rohden.denz.data.summary.SessionAchievementsSource
import dk.rohden.denz.data.summary.SessionGoalProgress
import dk.rohden.denz.data.summary.SessionGoalProgressSource
import dk.rohden.denz.data.summary.SummaryBodyCardSource
import dk.rohden.denz.data.workout.BodyweightLookup
import dk.rohden.denz.data.workout.BodyweightSource
import dk.rohden.denz.data.workout.ClosedWorkouts
import dk.rohden.denz.data.workout.toEntity
import dk.rohden.denz.data.workout.toLogEntity
import dk.rohden.denz.data.workout.toWorkout
import dk.rohden.denz.domain.comparison.ComparisonChooser
import dk.rohden.denz.domain.comparison.ComparisonKind
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.Discard
import dk.rohden.denz.domain.workout.EditValues
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.RemoveSet
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Volume
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutEdit
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.domain.workout.activeWorkout
import dk.rohden.denz.testing.GatedDispatcher
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.WorkoutFixture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.Instant

private val STARTED = Instant.parse("2027-01-04T17:00:00Z")

/** The summary over real storage: its victories, stats, volume and review note. */
@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class WorkoutSummaryViewModelTest {
    private val data = MasterDataFixture()
    private val workouts by lazy { WorkoutFixture(data) }
    private val viewModels = ViewModelStore()

    // Every view model there was, as one that another replaces is cancelled but may still run.
    private val viewModelJobs = mutableListOf<Job>()
    private val gates = mutableListOf<GatedDispatcher>()
    private var bodyweightKg: Double? = null
    private var earlier = 0
    private var achievements: SessionAchievementsSource = NoSessionAchievements()
    private var goals: SessionGoalProgressSource = NoSessionGoalProgress()
    private var bodyCard: SummaryBodyCardSource = NoBodyCard()
    private lateinit var viewModel: WorkoutSummaryViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        data.seed()
        data.useWeightUnit(WeightUnit.KG)
        data.addChestExercise("press", "Bench press")
        data.exerciseRepository.saveMovement(
            "pull",
            "Pull-up",
            NewExercise(
                muscleIds = listOf(defaultId("chest")),
                options =
                    listOf(NewOption("pull-option", equipmentId("cable"), WeightConvention.Known.ASSISTED, 0)),
            ),
        )
        data.awaitWrites()
    }

    @After
    fun close() {
        // Also after a failure, as what is held back would never end.
        gates.forEach { it.open() }
        viewModels.clear()
        runBlocking { viewModelJobs.forEach { it.cancelAndJoin() } }
        // The rest timer reads storage, which the database must outlast.
        workouts.stopProcess()
        data.close()
        Dispatchers.resetMain()
    }

    private fun open(
        workoutId: String = "log",
        records: RecordsRepository = workouts.records(Dispatchers.Default),
        saved: SavedStateHandle = SavedStateHandle(mapOf("workoutId" to workoutId)),
    ) {
        viewModel =
            WorkoutSummaryViewModel(
                saved,
                workouts.store,
                workouts.repository,
                data.exerciseRepository,
                data.programRepository,
                object : BodyweightSource {
                    override fun observeLookup() = flowOf(BodyweightLookup { _, _ -> bodyweightKg })
                },
                records,
                achievements,
                goals,
                bodyCard,
                workouts.device,
                Dispatchers.Default,
            )
        viewModelJobs += viewModel.viewModelScope.coroutineContext.job
        viewModels.put("summary", viewModel)
    }

    private fun await(condition: (SummaryUiState) -> Boolean = { it.loaded }): SummaryUiState {
        lateinit var state: SummaryUiState
        runBlocking {
            viewModel.uiState.test {
                do {
                    state = awaitItem()
                } while (!condition(state))
                cancelAndIgnoreRemainingEvents()
            }
        }
        return state
    }

    private fun summary(): SummaryUiState {
        open()
        return await()
    }

    private fun sets(
        vararg values: Pair<Int, Double>,
        status: SetStatus = SetStatus.Known.COMPLETED,
        kind: SetKind = SetKind.Known.WORKING,
    ) = values.map { (reps, weightKg) -> WorkoutSet("", 0, kind, status, SetValues(reps, weightKg)) }

    private fun entry(
        sets: List<WorkoutSet>,
        exercise: String = "press",
        convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
        trackingType: TrackingType = TrackingType.Known.REPS_WEIGHT,
    ) = WorkoutExercise(
        id = "",
        position = 0,
        exerciseId = exercise,
        optionId = "$exercise-option",
        plannedOptionId = null,
        blockId = null,
        trackingType = trackingType,
        convention = convention,
        sets = sets,
    )

    private fun pullUps(vararg values: Pair<Int, Double>) =
        entry(sets(*values), "pull", WeightConvention.Known.ASSISTED)

    /** Ids and positions follow the order, and each set is completed a minute after the one before it. */
    private fun store(
        vararg entries: WorkoutExercise,
        id: String = "log",
        startedAt: Instant = STARTED,
        state: WorkoutState = WorkoutState.Known.COMPLETED,
        finishedAt: Instant = startedAt.plus(Duration.ofMinutes(65)),
        reviewCount: Int = 0,
    ) {
        var minute = 0L
        val exercises =
            entries.mapIndexed { index, entry ->
                entry.copy(
                    id = "$id-$index",
                    position = index,
                    sets =
                        entry.sets.mapIndexed { position, set ->
                            set.copy(
                                id = "$id-$index-$position",
                                position = position,
                                completedAt =
                                    startedAt
                                        .plus(Duration.ofMinutes(++minute))
                                        .takeIf { set.status == SetStatus.Known.COMPLETED },
                            )
                        },
                )
            }
        val workout =
            activeWorkout(*exercises.toTypedArray()).copy(
                id = id,
                name = "Push",
                startedAt = startedAt,
                state = state,
                finishedAt = finishedAt,
                reviewPending = reviewCount > 0,
                reviewCount = reviewCount,
            )
        runBlocking {
            data.database.workoutDao().insert(workout.toLogEntity(startedAt))
            data.database.workoutDao().insertExercises(exercises.map { it.toEntity(id, startedAt) })
            data.database.workoutDao().insertSets(
                exercises.flatMap { entry -> entry.sets.map { it.toEntity(id, entry.id, startedAt) } },
            )
        }
    }

    private fun before(vararg entries: WorkoutExercise) =
        store(*entries, id = "earlier-${++earlier}", startedAt = STARTED.minus(Duration.ofDays(8L - earlier)))

    private fun SummaryVictory.of(type: RecordType) = records.filter { it.record.type == type }

    @Test
    fun theBestNewValueOfEachTypeIsListedOnceWithWhatThereWasBefore() {
        before(entry(sets(5 to 80.0)))
        store(entry(sets(5 to 82.5, 5 to 85.0)))

        val victory = summary().victories.single()

        assertThat(victory.name).isEqualTo("Barbell Bench press")
        val heaviest = victory.of(RecordType.HEAVIEST).single()
        assertThat(heaviest.record.value).isEqualTo(RecordValue(85.0, 5))
        assertThat(heaviest.previous).isEqualTo(RecordValue(80.0, 5))
    }

    @Test
    fun heaviestAndEstimatedOneRepMaxOfOneExerciseAreOneNewPb() {
        before(entry(sets(5 to 80.0)))
        store(entry(sets(5 to 85.0)))

        val state = summary()

        assertThat(state.victories.size).isEqualTo(1)
        assertThat(
            state.victories
                .single()
                .records
                .map { it.record.type },
        ).containsExactly(RecordType.HEAVIEST, RecordType.E1RM)
    }

    @Test
    fun severalExercisesAreListedInWorkoutOrder() {
        before(entry(sets(5 to 80.0)), pullUps(5 to 30.0))
        store(pullUps(5 to 20.0), entry(sets(5 to 85.0)))

        assertThat(summary().victories.map { it.name })
            .containsExactly("Assisted Cable Pull-up", "Barbell Bench press")
    }

    @Test
    fun anExerciseDoneForTheFirstTimeIsNotListed() {
        store(entry(sets(12 to 16.0, 12 to 20.0)))

        assertThat(summary().victories).isEmpty()
    }

    @Test
    fun mostRepsAreListedAtTheHeaviestWeightOnly() {
        before(entry(sets(10 to 60.0, 8 to 70.0, 5 to 80.0)))
        store(entry(sets(12 to 60.0, 9 to 70.0)))

        val reps =
            summary()
                .victories
                .single()
                .of(RecordType.REPS_AT_WEIGHT)
                .single()

        assertThat(reps.record.value).isEqualTo(RecordValue(70.0, 9))
        assertThat(reps.previous).isEqualTo(RecordValue(70.0, 8))
    }

    @Test
    fun theRepRecordOfTheHeaviestSetIsNotListedBesideIt() {
        data.usePbMinReps(5)
        before(entry(sets(5 to 80.0, 3 to 85.0)))
        store(entry(sets(5 to 85.0)))

        val victory = summary().victories.single()

        assertThat(victory.of(RecordType.HEAVIEST).single().previous).isEqualTo(RecordValue(80.0, 5))
        assertThat(victory.of(RecordType.REPS_AT_WEIGHT)).isEmpty()
    }

    @Test
    fun theStatsOfAPartialWorkout() {
        val done = entry(sets(8 to 60.0, 8 to 60.0, 8 to 60.0))
        val partly = entry(sets(8 to 60.0, 8 to 60.0, 8 to 60.0) + sets(8 to 60.0, status = SetStatus.Known.SKIPPED))
        val skipped = entry(sets(8 to 60.0, status = SetStatus.Known.SKIPPED))
        store(done, done, done, done, partly, skipped)

        val stats = summary().stats

        assertThat(stats.durationMinutes).isEqualTo(65L)
        assertThat(stats.exercisesDone).isEqualTo(5)
        assertThat(stats.statuses).containsExactly(
            ExerciseStatus.COMPLETED,
            ExerciseStatus.COMPLETED,
            ExerciseStatus.COMPLETED,
            ExerciseStatus.COMPLETED,
            ExerciseStatus.PARTIAL,
            ExerciseStatus.SKIPPED,
        )
        assertThat(stats.setsDone).isEqualTo(15)
        assertThat(stats.sets).isEqualTo(17)
    }

    @Test
    fun anAutoFinishedWorkoutLastsUntilItsLastCompletedSet() {
        // The 60th set is completed an hour after the start.
        store(
            entry(sets(*Array(60) { 8 to 60.0 })),
            state = WorkoutState.Known.AUTO_FINISHED,
            finishedAt = STARTED.plus(Duration.ofHours(4)),
        )

        assertThat(summary().stats.durationMinutes).isEqualTo(60L)
    }

    @Test
    fun warmUpsAreNotCountedAsSets() {
        val warmUps = sets(5 to 20.0, 5 to 30.0, 5 to 40.0, 5 to 50.0, kind = SetKind.Known.WARMUP)
        store(entry(warmUps + sets(*Array(12) { 8 to 60.0 })))

        val stats = summary().stats

        assertThat(stats.setsDone).isEqualTo(12)
        assertThat(stats.sets).isEqualTo(12)
    }

    @Test
    fun anExerciseAddedTwiceCountsTwice() {
        val plank =
            entry(
                listOf(
                    WorkoutSet("", 0, SetKind.Known.WORKING, SetStatus.Known.COMPLETED, SetValues(null, null, 60.0)),
                ),
                trackingType = TrackingType.Known.DURATION,
            )
        store(entry(sets(8 to 60.0)), entry(sets(8 to 60.0)), plank)

        val stats = summary().stats

        assertThat(stats.exercisesDone).isEqualTo(3)
        assertThat(stats.statuses.size).isEqualTo(3)
    }

    @Test
    fun theVolumeKeepsTheRepsOfAnUnknownBodyweightApart() {
        val pushUps = entry(sets(45 to 0.0), "push", WeightConvention.Known.BODYWEIGHT)
        store(entry(sets(12 to 60.0, 12 to 60.0)), pushUps)

        assertThat(summary().volume).isEqualTo(Volume(kilograms = 1_440.0, bodyweightReps = 45))
    }

    @Test
    fun theVolumeUsesTheBodyweightThereIs() {
        bodyweightKg = 80.0
        store(entry(sets(10 to 0.0), "push", WeightConvention.Known.BODYWEIGHT))

        assertThat(summary().volume).isEqualTo(Volume(kilograms = 800.0))
    }

    private fun runs(
        vararg metres: Double,
        kind: SetKind = SetKind.Known.WORKING,
    ) = metres.map {
        WorkoutSet("", 0, kind, SetStatus.Known.COMPLETED, SetValues(durationSeconds = 600.0, distanceM = it))
    }

    private fun run(sets: List<WorkoutSet>) = entry(sets, trackingType = TrackingType.Known.DISTANCE_DURATION)

    private fun duration(seconds: Double) =
        entry(
            listOf(
                WorkoutSet("", 0, SetKind.Known.WORKING, SetStatus.Known.COMPLETED, SetValues(null, null, seconds)),
            ),
            trackingType = TrackingType.Known.DURATION,
        )

    @Test
    fun theVolumeIsComparedWithSomethingFromTheCatalogue() {
        store(entry(sets(*Array(13) { 10 to 65.0 })))

        val state = summary()

        assertThat(state.volume).isEqualTo(Volume(kilograms = 8_450.0))
        assertThat(state.volumeComparison).isEqualTo(
            ComparisonChooser.choose(8_450.0, ComparisonKind.MASS, "log"),
        )
        assertThat(state.volumeComparison).isNotNull()
    }

    @Test
    fun aRunAloneHasADistanceWithItsComparisonAndNoVolume() {
        store(run(runs(5_000.0)))

        val state = summary()

        assertThat(state.volume).isNull()
        assertThat(state.volumeComparison).isNull()
        assertThat(state.distanceM).isEqualTo(5_000.0)
        assertThat(state.distanceComparison?.item?.kind).isEqualTo(ComparisonKind.DISTANCE)
    }

    @Test
    fun theDistanceOfAWarmUpCounts() {
        store(run(runs(1_000.0, kind = SetKind.Known.WARMUP) + runs(5_000.0)))

        assertThat(summary().distanceM).isEqualTo(6_000.0)
    }

    @Test
    fun aStoredDistanceOutOfRangeIsLeftOutOfTheTotal() {
        store(run(runs(1_000_001.0) + runs(5_000.0) + runs(Double.POSITIVE_INFINITY)))

        assertThat(summary().distanceM).isEqualTo(5_000.0)
    }

    @Test
    fun theSummaryOfAFinishIsShownOnlyWithTheRecordsOfItsSets() {
        before(entry(sets(5 to 80.0)))
        val closed = ClosedWorkouts(workouts.store)
        val install = workouts.await { workouts.installId.get() }
        val done = entry(sets(5 to 85.0).map { it.copy(id = "done", completedAt = STARTED) }).copy(id = "entry")
        runBlocking { workouts.store.start(activeWorkout(done).copy(ownerInstallId = install)).await() }
        val gate = GatedDispatcher().also { gates += it }
        open("workout", records = workouts.records(gate))
        val collected = data.scope.launch { viewModel.uiState.collect {} }
        gate.runUntil({ viewModel.uiState.value.activeId != null })
        gate.runUntilQuiet()

        runBlocking(Dispatchers.Main) { closed.finish() }

        // The finished workout is read, while its records are still held back.
        await { it.activeId == null }
        assertThat(viewModel.uiState.value.loaded).isFalse()
        gate.open()
        assertThat(await { it.loaded && it.activeId == null }.victories.size).isEqualTo(1)
        collected.cancel()
    }

    @Test
    fun aVolumeBelowTheLightestObjectHasNoComparison() {
        store(entry(sets(4 to 2.0)))

        val state = summary()

        assertThat(state.volume).isEqualTo(Volume(kilograms = 8.0))
        assertThat(state.volumeComparison).isNull()
    }

    @Test
    fun theSameSummaryOpenedAgainShowsTheSameComparison() {
        store(entry(sets(*Array(13) { 10 to 65.0 })))
        val first = summary().volumeComparison
        viewModels.clear()

        assertThat(summary().volumeComparison).isEqualTo(first)
        assertThat(first).isNotNull()
    }

    @Test
    fun theCountIsTheSameInPounds() {
        store(entry(sets(*Array(13) { 10 to 65.0 })))
        val inKilograms = summary().volumeComparison
        viewModels.clear()
        data.useWeightUnit(WeightUnit.LB)
        open()

        val inPounds = await { it.loaded && it.units.weightUnit == WeightUnit.LB }

        assertThat(inPounds.volume).isEqualTo(Volume(kilograms = 8_450.0))
        assertThat(inPounds.volumeComparison).isEqualTo(inKilograms)
    }

    @Test
    fun aWorkoutOfDurationsHasNeitherVolumeNorDistance() {
        store(duration(60.0))

        val state = summary()

        assertThat(state.volume).isNull()
        assertThat(state.distanceM).isNull()
        assertThat(SummarySections.order(state)).containsExactly(SummarySection.WORKOUT_DONE, SummarySection.STATS)
    }

    @Test
    fun aWorkoutWithEverySetSkippedHasNoVolumeAndNothingDone() {
        store(entry(sets(8 to 60.0, 8 to 60.0, status = SetStatus.Known.SKIPPED)))

        val state = summary()

        assertThat(state.volume).isNull()
        assertThat(state.stats.anyCompleted).isFalse()
        assertThat(state.stats.exercisesDone).isEqualTo(0)
        assertThat(state.stats.sets).isEqualTo(2)
    }

    @Test
    fun aPendingReviewIsShownUntilItIsMarkedReviewed() {
        store(entry(sets(8 to 60.0)), state = WorkoutState.Known.AUTO_FINISHED, reviewCount = 2)
        assertThat(summary().skippedByAutoFinish).isEqualTo(2)

        viewModel.markReviewed()

        await { it.loaded && it.skippedByAutoFinish == null }
        assertThat(checkNotNull(workouts.stored("log")).toWorkout().reviewPending).isFalse()
    }

    @Test
    fun aDismissedReviewShowsNoNote() {
        store(entry(sets(8 to 60.0)), state = WorkoutState.Known.AUTO_FINISHED)

        assertThat(summary().skippedByAutoFinish).isNull()
    }

    @Test
    fun aDiscardThatArrivesWhileItIsShownLeavesTheMessageOnly() {
        store(entry(sets(8 to 60.0)))
        assertThat(summary().discarded).isFalse()

        workouts.writer.write("log", Discard(), STARTED.plusSeconds(1), workouts.writer.nextSequence())

        assertThat(await { it.discarded }.victories).isEmpty()
        assertThat(checkNotNull(workouts.stored("log")).log.deletedAt).isNotNull()
    }

    @Test
    fun anUndoneFinishMakesTheWorkoutActiveAgain() {
        val closed = ClosedWorkouts(workouts.store)
        val install = workouts.await { workouts.installId.get() }
        val workout = activeWorkout(entry(sets(8 to 60.0)).copy(id = "entry")).copy(ownerInstallId = install)
        runBlocking { workouts.store.start(workout).await() }
        runBlocking(Dispatchers.Main) { closed.finish() }
        open("workout")
        assertThat(await { it.loaded && it.activeId == null }.discarded).isFalse()

        runBlocking(Dispatchers.Main) { closed.undo(checkNotNull(closed.undoable.value).id) }

        assertThat(await { it.activeId != null }.activeId).isEqualTo("workout")
    }

    @Test
    fun aLongRecalculationKeepsThePreviousVictoriesAndShowsProgress() {
        before(entry(sets(8 to 80.0)))
        store(entry(sets(3 to 90.0)))
        val gate = GatedDispatcher().also { gates += it }
        val records = workouts.records(gate)
        open(records = records)
        val collected = data.scope.launch { viewModel.uiState.collect {} }
        gate.runUntil({
            viewModel.uiState.value.victories
                .isNotEmpty()
        })

        data.usePbMinReps(5)
        gate.runUntil({ records.status.value is RecomputeStatus.Running })

        val updating = await { it.updatingRecords != null }
        assertThat(updating.updatingRecords).isEqualTo(0)
        assertThat(updating.victories.isNotEmpty()).isTrue()
        gate.open()
        await { it.updatingRecords == null && it.victories.isEmpty() }
        collected.cancel()
    }

    private fun edit(
        workoutId: String,
        edit: WorkoutEdit,
    ) {
        workouts.writer.write(workoutId, edit, STARTED.plusSeconds(1), workouts.writer.nextSequence())
        data.awaitWrites()
    }

    private fun correct(
        workoutId: String,
        reps: Int,
        weightKg: Double,
    ) = edit(workoutId, EditValues("$workoutId-0-0", SetValues(reps, weightKg)))

    private fun storedWeight(workoutId: String) =
        checkNotNull(workouts.stored(workoutId))
            .toWorkout()
            .exercises
            .first()
            .sets
            .first()
            .values
            .weightKg

    @Test
    fun aCorrectedSetIsNoLongerListedAndTheVolumeFollows() {
        storeNewRecord()
        assertThat(summary().victories.size).isEqualTo(1)

        correct("log", 5, 75.0)

        assertThat(await { it.victories.isEmpty() && it.volume == Volume(kilograms = 375.0) }.discarded).isFalse()
        assertThat(storedWeight("log")).isEqualTo(75.0)
    }

    @Test
    fun aCorrectedEarlierLogRemovesTheLaterRecord() {
        storeNewRecord()
        assertThat(summary().victories.size).isEqualTo(1)

        correct("earlier-1", 5, 90.0)

        assertThat(await { it.victories.isEmpty() }.volume).isEqualTo(Volume(kilograms = 425.0))
        assertThat(storedWeight("earlier-1")).isEqualTo(90.0)
    }

    @Test
    fun aRemovedSetLeavesTheStats() {
        store(entry(sets(8 to 60.0, 8 to 60.0)))
        assertThat(summary().stats.setsDone).isEqualTo(2)

        edit("log", RemoveSet("log-0-1"))

        assertThat(await { it.stats.setsDone == 1 }.stats.sets).isEqualTo(1)
    }

    private val earned = SessionAchievement("achieved", "Barbell Chest Press 8RM ≥ 100 kg", "trophy")
    private val weekly = SessionGoalProgress("weekly", "4 sessions/week", 0.5f, 0.75f, false, "2/4", "3/4")

    private fun achievements(shown: MutableStateFlow<List<SessionAchievement>>) =
        object : SessionAchievementsSource {
            override fun observe(workoutId: String) = shown.takeIf { workoutId == "log" } ?: flowOf(emptyList())
        }

    private fun goals(vararg progress: SessionGoalProgress) =
        object : SessionGoalProgressSource {
            override fun observe(workoutId: String) = flowOf(progress.toList().takeIf { workoutId == "log" }.orEmpty())
        }

    private fun bodyCard(due: Boolean) =
        object : SummaryBodyCardSource {
            override fun observeDue() = flowOf(due)
        }

    @Test
    fun beforeGoalsExistThereAreNoAchievementsAndNoGoalProgress() {
        store(entry(sets(8 to 60.0)))

        val state = summary()

        assertThat(state.achievements).isEmpty()
        assertThat(state.goals).isEmpty()
        assertThat(state.bodyCardDue).isFalse()
    }

    @Test
    fun theAchievementsAndGoalProgressOfThisSessionAreShownAsProvided() {
        val untexted = SessionGoalProgress("volume", "10 t/week", 0.6f, 0.75f, false)
        achievements = achievements(MutableStateFlow(listOf(earned)))
        goals = goals(weekly, untexted)
        store(entry(sets(8 to 60.0)))

        val state = summary()

        assertThat(state.achievements).containsExactly(earned)
        assertThat(state.goals).containsExactly(weekly, untexted)
    }

    @Test
    fun theBodyCardIsDueWhenItsSourceSaysSo() {
        bodyCard = bodyCard(due = true)
        store(entry(sets(8 to 60.0)))

        assertThat(summary().bodyCardDue).isTrue()
    }

    @Test
    fun theBodyCardIsNotDueWhenItsSourceSaysNot() {
        bodyCard = bodyCard(due = false)
        store(entry(sets(8 to 60.0)))

        assertThat(summary().bodyCardDue).isFalse()
    }

    private fun finished(workoutId: String = "log") =
        SavedStateHandle(mapOf("workoutId" to workoutId, "fromFinish" to true))

    private fun storeNewRecord() {
        before(entry(sets(5 to 80.0)))
        store(entry(sets(5 to 85.0)))
    }

    @Test
    fun theSummaryOfAFinishWithANewPbIsCelebratedOnce() {
        storeNewRecord()
        val saved = finished()
        open(saved = saved)
        await { it.celebrate }

        viewModel.setCelebrated()

        assertThat(await { !it.celebrate }.victories.size).isEqualTo(1)
        // A new process gets back what was saved.
        viewModels.clear()
        open(saved = SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) }))
        assertThat(await().celebrate).isFalse()
    }

    @Test
    fun aSummaryOpenedFromTheLogIsNotCelebrated() {
        storeNewRecord()

        val state = summary()

        assertThat(state.victories.size).isEqualTo(1)
        assertThat(state.celebrate).isFalse()
    }

    @Test
    fun withoutVictoriesThereIsNothingToCelebrate() {
        goals = goals(weekly)
        store(entry(sets(8 to 60.0)))
        open(saved = finished())

        val state = await()

        assertThat(state.goals).containsExactly(weekly)
        assertThat(state.celebrate).isFalse()
    }

    @Test
    fun anAchievementThatArrivesAfterTheSummaryOpenedIsCelebrated() {
        val shown = MutableStateFlow(emptyList<SessionAchievement>())
        achievements = achievements(shown)
        store(entry(sets(8 to 60.0)))
        open(saved = finished())
        assertThat(await().celebrate).isFalse()

        shown.value = listOf(earned)

        assertThat(await { it.celebrate }.achievements).containsExactly(earned)
    }

    @Test
    fun theHapticFollowsTheSetDoneSetting() {
        runBlocking { workouts.device.setSetDoneHaptics(false) }
        store(entry(sets(8 to 60.0)))

        assertThat(summary().setDoneHaptics).isFalse()
    }
}
