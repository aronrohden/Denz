package dk.rohden.denz.data.records

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.doesNotContain
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEmpty
import assertk.assertions.isSameInstanceAs
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.data.workout.WorkoutWriter
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.records.RecordTimeline
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.workout.AddSet
import dk.rohden.denz.domain.workout.ChangeStatus
import dk.rohden.denz.domain.workout.Discard
import dk.rohden.denz.domain.workout.EditValues
import dk.rohden.denz.domain.workout.RemoveSet
import dk.rohden.denz.domain.workout.Restore
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WORKOUT_START
import dk.rohden.denz.domain.workout.WorkoutEdit
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.domain.workout.activeWorkout
import dk.rohden.denz.domain.workout.workoutExercise
import dk.rohden.denz.domain.workout.workoutSet
import dk.rohden.denz.testing.GatedDispatcher
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

private val BARBELL = RecordKey("press", "barbell")
private val SQUAT = RecordKey("squat", null)
private val LUNGE = RecordKey("lunge", null)
private val DIP = RecordKey("dip", null)
private val RUN = RecordKey("run", "treadmill")

private const val LOG_QUERY = "FROM workout_exercise e"

/** What is shown follows the logs and the thresholds while it is observed. */
@RunWith(RobolectricTestRunner::class)
class RecordsFollowChangesTest {
    private val queries = CopyOnWriteArrayList<String>()
    private val data = MasterDataFixture(onQuery = { queries += it })
    private val repository = RecordsRepository(data.database, data.exerciseRepository, Dispatchers.Default)
    private val writer = WorkoutWriter(data.database, data.queue, data.clock)

    @Before
    fun setUp() {
        data.seed()
        exercise(
            "press",
            options = listOf(NewOption("barbell", equipmentId("barbell"), WeightConvention.Known.TOTAL_INCL_BAR, 0)),
        )
        exercise("squat")
        exercise("lunge")
        exercise("dip")
        exercise(
            "run",
            TrackingType.Known.DISTANCE_DURATION,
            listOf(NewOption("treadmill", equipmentId("barbell"), WeightConvention.Known.TOTAL_INCL_BAR, 0)),
        )
    }

    @After
    fun close() = data.close()

    private fun exercise(
        id: String,
        trackingType: TrackingType.Known = TrackingType.Known.REPS_WEIGHT,
        options: List<NewOption> = emptyList(),
    ) {
        data.exerciseRepository.saveMovement(
            id,
            id,
            NewExercise(muscleIds = listOf(defaultId("chest")), trackingType = trackingType, options = options),
        )
        data.awaitWrites()
    }

    private fun done(
        reps: Int,
        kilograms: Double,
    ) = workoutSet("", status = SetStatus.Known.COMPLETED, values = SetValues(reps, kilograms))

    private fun store(
        id: String,
        day: Long,
        vararg sets: WorkoutSet,
        key: RecordKey = BARBELL,
        trackingType: TrackingType = TrackingType.Known.REPS_WEIGHT,
    ) {
        val convention =
            if (key.optionId == null) {
                WeightConvention.fromCode(WorkoutExercise.NO_CODE)
            } else {
                WeightConvention.Known.TOTAL_INCL_BAR
            }
        val entry =
            workoutExercise("$id-entry", 0, *Array(sets.size) { sets[it].copy(id = "$id-$it", position = it) })
                .copy(
                    exerciseId = key.exerciseId,
                    optionId = key.optionId,
                    trackingType = trackingType,
                    convention = convention,
                )
        val workout =
            activeWorkout(entry).copy(
                id = id,
                state = WorkoutState.Known.COMPLETED,
                startedAt = WORKOUT_START.plus(Duration.ofDays(day)),
            )
        runBlocking(Dispatchers.IO) { check(writer.insert(workout, writer.nextSequence()).await()) }
    }

    private fun write(
        workoutId: String,
        edit: WorkoutEdit,
    ) = runBlocking(Dispatchers.IO) {
        check(writer.write(workoutId, edit, data.clock.instant(), writer.nextSequence()).await())
    }

    private fun Map<RecordKey, RecordTimeline>.main(key: RecordKey) = getValue(key).current().main?.value

    private fun Map<RecordKey, RecordTimeline>.weights(key: RecordKey) =
        getValue(key)
            .current()
            .all
            .mapNotNull { it.value.weightKg }
            .distinct()

    private suspend fun ReceiveTurbine<Map<RecordKey, RecordTimeline>>.await(
        key: RecordKey,
        value: RecordValue?,
    ): Map<RecordKey, RecordTimeline> {
        var shown = awaitItem()
        while (shown.main(key) != value) shown = awaitItem()
        return shown
    }

    private fun observing(
        vararg keys: RecordKey,
        check: suspend ReceiveTurbine<Map<RecordKey, RecordTimeline>>.() -> Unit,
    ) = runBlocking {
        repository.observeTimelines(keys.toSet()).test {
            check()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun correctingATypoStopsUsingTheWrongWeightAndLeavesOtherRecordsAsTheyWere() {
        store("past", 0, done(5, 600.0))
        store("other", 1, done(5, 100.0), key = SQUAT)

        observing(BARBELL, SQUAT) {
            val before = await(BARBELL, RecordValue(600.0, 5))

            write("past", EditValues("past-0", SetValues(5, 60.0)))
            val after = await(BARBELL, RecordValue(60.0, 5))

            assertThat(after.weights(BARBELL)).doesNotContain(600.0)
            assertThat(after.getValue(SQUAT)).isSameInstanceAs(before.getValue(SQUAT))
        }
    }

    @Test
    fun anAddedAndARemovedSetChangeTheRecord() {
        store("past", 0, done(5, 80.0))

        observing(BARBELL) {
            await(BARBELL, RecordValue(80.0, 5))

            write("past", AddSet("past-entry", done(5, 90.0).copy(id = "added", position = 1)))
            await(BARBELL, RecordValue(90.0, 5))

            write("past", RemoveSet("added"))
            await(BARBELL, RecordValue(80.0, 5))
        }
    }

    @Test
    fun aSetSwitchedBetweenSkippedAndCompletedLeavesAndReturns() {
        store("past", 0, done(5, 80.0), done(5, 90.0))

        observing(BARBELL) {
            await(BARBELL, RecordValue(90.0, 5))

            write("past", ChangeStatus("past-1", SetStatus.Known.SKIPPED, SetValues(5, 90.0)))
            await(BARBELL, RecordValue(80.0, 5))

            write("past", ChangeStatus("past-1", SetStatus.Known.COMPLETED, SetValues(5, 90.0)))
            await(BARBELL, RecordValue(90.0, 5))
        }
    }

    @Test
    fun undoingADiscardBringsTheRecordBack() {
        store("first", 0, done(5, 100.0), key = SQUAT)
        store("best", 1, done(5, 140.0), key = SQUAT)

        observing(SQUAT) {
            await(SQUAT, RecordValue(140.0, 5))

            write("best", Discard())
            await(SQUAT, RecordValue(100.0, 5))

            write("best", Restore)
            await(SQUAT, RecordValue(140.0, 5))
        }
    }

    @Test
    fun raisingTheDefaultWorksTheRecordsOutAgainWithoutReadingTheLogs() {
        store("past", 0, done(3, 90.0), done(5, 80.0), key = SQUAT)
        store("press", 1, done(3, 90.0), done(5, 80.0))

        observing(SQUAT, BARBELL) {
            var shown = await(SQUAT, RecordValue(90.0, 3))
            assertThat(shown.main(BARBELL)).isEqualTo(RecordValue(90.0, 3))
            assertThat(queries.filter { LOG_QUERY in it }).isNotEmpty()
            queries.clear()

            data.usePbMinReps(5)
            while (shown.main(SQUAT) != RecordValue(80.0, 5) || shown.main(BARBELL) != RecordValue(80.0, 5)) {
                shown = awaitItem()
            }

            assertThat(queries.filter { LOG_QUERY in it }).isEmpty()
        }
    }

    @Test
    fun anOptionsOwnMinimumRepsIsNotAffectedByTheDefault() {
        data.optionRepository.setPbMinReps("barbell", 3)
        data.awaitWrites()
        store("press", 0, done(3, 90.0), done(5, 80.0))
        store("past", 1, done(3, 90.0), done(5, 80.0), key = SQUAT)

        observing(BARBELL, SQUAT) {
            val before = await(BARBELL, RecordValue(90.0, 3))

            data.usePbMinReps(5)
            val after = await(SQUAT, RecordValue(80.0, 5))

            assertThat(after.main(BARBELL)).isEqualTo(RecordValue(90.0, 3))
            assertThat(after.getValue(BARBELL)).isSameInstanceAs(before.getValue(BARBELL))
        }
    }

    @Test
    fun anOptionsMinimumRepsChangesItsRecords() {
        store("press", 0, done(3, 90.0), done(5, 80.0))

        observing(BARBELL) {
            await(BARBELL, RecordValue(90.0, 3))

            data.optionRepository.setPbMinReps("barbell", 5)

            await(BARBELL, RecordValue(80.0, 5))
        }
    }

    @Test
    fun aMinimumDistanceLeavesShorterRunsOutOfThePace() {
        fun run(
            metres: Double,
            seconds: Double,
        ) = workoutSet(
            "",
            status = SetStatus.Known.COMPLETED,
            kind = SetKind.Known.WORKING,
            values = SetValues(distanceM = metres, durationSeconds = seconds),
        )
        store(
            "runs",
            0,
            run(1_000.0, 240.0),
            run(5_000.0, 1_500.0),
            key = RUN,
            trackingType = TrackingType.Known.DISTANCE_DURATION,
        )

        fun Map<RecordKey, RecordTimeline>.pace() = getValue(RUN).current()[RecordType.FASTEST_PACE]?.value

        observing(RUN) {
            assertThat(awaitItem().pace()).isEqualTo(RecordValue(durationSeconds = 240.0, distanceM = 1_000.0))

            data.optionRepository.setPbMinDistance("treadmill", 5_000.0)

            var shown = awaitItem()
            while (shown.pace()?.distanceM != 5_000.0) shown = awaitItem()
            assertThat(shown.pace()).isEqualTo(RecordValue(durationSeconds = 1_500.0, distanceM = 5_000.0))
        }
    }

    /** Observes three exercises that follow the default, on a dispatcher that moves only when told. */
    private inner class Held {
        val gate = GatedDispatcher()
        val held = RecordsRepository(data.database, data.exerciseRepository, gate)
        val shown = mutableListOf<Map<RecordKey, RecordTimeline>>()
        private val scope = CoroutineScope(gate + Job())

        init {
            listOf(SQUAT, LUNGE, DIP).forEachIndexed { day, key ->
                store(key.exerciseId + "-log", day.toLong(), done(3, 90.0), done(5, 80.0), key = key)
            }
            scope.launch { held.observeTimelines(setOf(SQUAT, LUNGE, DIP)).collect { shown += it } }
            gate.runUntil({ shown.isNotEmpty() })
        }

        fun runUntil(status: RecomputeStatus) = gate.runUntil({ held.status.value == status })

        fun heaviest() = shown.last().let { records -> listOf(SQUAT, LUNGE, DIP).map { records.main(it)?.weightKg } }

        fun cancel() {
            scope.cancel()
            gate.runAll()
        }
    }

    @Test
    fun progressCountsTheKeysLeftWhileThePreviousRecordsStay() {
        val observed = Held()
        assertThat(observed.held.status.value).isEqualTo(RecomputeStatus.Idle)

        data.usePbMinReps(5)
        (0..2).forEach { done ->
            observed.runUntil(RecomputeStatus.Running(done, 3))
            assertThat(observed.shown.size).isEqualTo(1)
        }
        observed.gate.runUntil({ observed.shown.size == 2 })

        assertThat(observed.held.status.value).isEqualTo(RecomputeStatus.Idle)
        assertThat(observed.heaviest()).containsExactly(80.0, 80.0, 80.0)
        observed.cancel()
    }

    @Test
    fun newInputStartsOverWithoutShowingWhatWasSuperseded() {
        val observed = Held()
        data.usePbMinReps(5)
        observed.runUntil(RecomputeStatus.Running(1, 3))

        // The run under way waits while the news of the newer default arrives.
        observed.gate.hold()
        data.usePbMinReps(1)
        observed.gate.runUntilQuiet()
        observed.gate.release()
        // Only the one already worked out again is left to redo.
        observed.runUntil(RecomputeStatus.Running(0, 1))
        observed.gate.runUntil({ observed.shown.size == 2 })

        assertThat(observed.held.status.value).isEqualTo(RecomputeStatus.Idle)
        assertThat(observed.heaviest()).containsExactly(90.0, 90.0, 90.0)
        observed.cancel()
    }

    @Test
    fun nothingIsLeftToDoWhenNobodyObservesAnyMore() {
        val observed = Held()
        data.usePbMinReps(5)
        observed.runUntil(RecomputeStatus.Running(1, 3))

        observed.cancel()

        assertThat(observed.held.status.value).isEqualTo(RecomputeStatus.Idle)
    }
}
