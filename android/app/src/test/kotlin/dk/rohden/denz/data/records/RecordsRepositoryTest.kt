package dk.rohden.denz.data.records

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNotSameInstanceAs
import assertk.assertions.isNull
import assertk.assertions.isSameInstanceAs
import assertk.assertions.isTrue
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.data.workout.toEntity
import dk.rohden.denz.data.workout.toLogEntity
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.records.RecordTimeline
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WORKOUT_START
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.domain.workout.activeWorkout
import dk.rohden.denz.domain.workout.workoutExercise
import dk.rohden.denz.domain.workout.workoutSet
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration

private val BARBELL = RecordKey("press", "barbell")
private val DUMBBELL = RecordKey("press", "dumbbell")
private val SQUAT = RecordKey("squat", null)

@RunWith(RobolectricTestRunner::class)
class RecordsRepositoryTest {
    private val data = MasterDataFixture()
    private val repository = RecordsRepository(data.database, data.exerciseRepository, Dispatchers.Default)

    @Before
    fun setUp() {
        data.seed()
        data.exerciseRepository.saveMovement(
            "press",
            "Chest Press",
            NewExercise(
                muscleIds = listOf(defaultId("chest")),
                options =
                    listOf(
                        NewOption("barbell", equipmentId("barbell"), WeightConvention.Known.TOTAL_INCL_BAR, 0),
                        NewOption("dumbbell", equipmentId("dumbbell"), WeightConvention.Known.PER_HAND, 1),
                    ),
            ),
        )
        data.exerciseRepository.saveMovement("squat", "Squat", NewExercise(muscleIds = listOf(defaultId("chest"))))
        data.awaitWrites()
    }

    @After
    fun close() = data.close()

    private fun done(
        reps: Int,
        kilograms: Double,
        kind: SetKind = SetKind.Known.WORKING,
        status: SetStatus = SetStatus.Known.COMPLETED,
    ) = workoutSet("", status = status, kind = kind, values = SetValues(reps, kilograms))

    private fun store(
        id: String,
        day: Long,
        vararg sets: WorkoutSet,
        key: RecordKey = BARBELL,
        convention: WeightConvention =
            when (key) {
                BARBELL -> WeightConvention.Known.TOTAL_INCL_BAR
                DUMBBELL -> WeightConvention.Known.PER_HAND
                else -> WeightConvention.fromCode(WorkoutExercise.NO_CODE)
            },
        state: WorkoutState = WorkoutState.Known.COMPLETED,
        discarded: Boolean = false,
        install: String = "install",
        trackingType: TrackingType = TrackingType.Known.REPS_WEIGHT,
    ) {
        val entry =
            workoutExercise("$id-entry", 0, *Array(sets.size) { sets[it].copy(id = "$id-$it", position = it) })
                .copy(
                    exerciseId = key.exerciseId,
                    optionId = key.optionId,
                    trackingType = trackingType,
                    convention = convention,
                )
        val startedAt = WORKOUT_START.plus(Duration.ofDays(day))
        val workout =
            activeWorkout(entry).copy(
                id = id,
                state = state,
                startedAt = startedAt,
                ownerInstallId = install,
                discardedAt = startedAt.takeIf { discarded },
            )
        runBlocking {
            data.database.workoutDao().insert(workout.toLogEntity(startedAt))
            data.database.workoutDao().insertExercises(listOf(entry.toEntity(id, startedAt)))
            data.database.workoutDao().insertSets(entry.sets.map { it.toEntity(id, entry.id, startedAt) })
        }
    }

    private fun timelines(vararg keys: RecordKey): Map<RecordKey, RecordTimeline> =
        runBlocking { repository.observeTimelines(keys.toSet()).first() }

    private fun records(key: RecordKey = BARBELL) = timelines(key).getValue(key).current()

    private fun heaviest(key: RecordKey = BARBELL) = records(key)[RecordType.HEAVIEST]?.value

    private suspend fun ReceiveTurbine<Map<RecordKey, RecordTimeline>>.awaitHeaviest(
        kilograms: Double,
    ): Map<RecordKey, RecordTimeline> {
        var shown = awaitItem()
        while (shown
                .getValue(BARBELL)
                .current()[RecordType.HEAVIEST]
                ?.value
                ?.weightKg != kilograms
        ) {
            shown = awaitItem()
        }
        return shown
    }

    private fun setPbMinReps(reps: Int) = runBlocking(Dispatchers.IO) { data.preferences.setPbMinRepsDefault(reps) }

    @Test
    fun eachEquipmentHasItsOwnRecords() {
        store("barbell", 0, done(5, 100.0))
        store("dumbbell", 1, done(5, 40.0), key = DUMBBELL)

        val shown = timelines(BARBELL, DUMBBELL)

        assertThat(
            shown
                .getValue(BARBELL)
                .current()
                .main
                ?.value,
        ).isEqualTo(RecordValue(100.0, 5))
        assertThat(
            shown
                .getValue(DUMBBELL)
                .current()
                .main
                ?.value,
        ).isEqualTo(RecordValue(40.0, 5))
        assertThat(shown.getValue(DUMBBELL).setup?.convention).isEqualTo(WeightConvention.Known.PER_HAND)
    }

    @Test
    fun anExerciseNeverLoggedHasNoRecord() {
        val records = records()

        assertThat(records.all).isEmpty()
        assertThat(records.main).isNull()
    }

    @Test
    fun warmUpSetsNeverCount() {
        store("one", 0, done(5, 120.0, SetKind.Known.WARMUP), done(5, 100.0))

        assertThat(heaviest()).isEqualTo(RecordValue(100.0, 5))
    }

    @Test
    fun skippedSetsOfAnAutoFinishedWorkoutNeverCount() {
        store(
            "auto",
            0,
            done(5, 140.0),
            done(5, 200.0, status = SetStatus.Known.SKIPPED),
            state = WorkoutState.Known.AUTO_FINISHED,
        )

        assertThat(records().all.mapNotNull { it.value.weightKg }.distinct()).containsExactly(140.0)
    }

    @Test
    fun aDiscardedWorkoutNeverCounts() {
        store("kept", 0, done(5, 100.0))
        store("discarded", 1, done(5, 110.0), discarded = true)

        assertThat(records().all.mapNotNull { it.value.weightKg }.distinct()).containsExactly(100.0)
    }

    @Test
    fun anOutOfRangeValueNeverCountsAndTheOthersStillDo() {
        store("synced", 0, done(5, 100_000.0), done(5, 100.0), done(5, Double.NaN), done(5, Double.POSITIVE_INFINITY))

        assertThat(records().all.mapNotNull { it.value.weightKg }.distinct()).containsExactly(100.0)
    }

    @Test
    fun anotherDevicesActiveWorkoutCountsOnceItIsFinished() {
        store("before", 0, done(5, 100.0))
        store("tablet", 1, done(5, 105.0), state = WorkoutState.Known.ACTIVE, install = "tablet")

        assertThat(heaviest()).isEqualTo(RecordValue(100.0, 5))

        runBlocking {
            val log = checkNotNull(data.database.workoutDao().findIncludingDeleted("tablet")).log
            data.database.workoutDao().update(log.copy(state = WorkoutState.Known.COMPLETED.code))
        }

        assertThat(heaviest()).isEqualTo(RecordValue(105.0, 5))
    }

    @Test
    fun onlySetsOfTheCurrentSetupCountAndComeBackWithIt() {
        store("per-hand", 0, done(5, 40.0), key = DUMBBELL)
        setConvention(WeightConvention.Known.SINGLE)
        store("single", 1, done(5, 30.0), key = DUMBBELL, convention = WeightConvention.Known.SINGLE)

        assertThat(heaviest(DUMBBELL)).isEqualTo(RecordValue(30.0, 5))
        assertThat(records(DUMBBELL).all.mapNotNull { it.value.weightKg }.distinct()).containsExactly(30.0)

        setConvention(WeightConvention.Known.PER_HAND)

        assertThat(heaviest(DUMBBELL)).isEqualTo(RecordValue(40.0, 5))
    }

    private fun setConvention(convention: WeightConvention.Known) {
        data.optionRepository.setConvention("dumbbell", convention)
        data.awaitWrites()
    }

    @Test
    fun anExerciseWithoutEquipmentFollowsTheDefaultMinimumReps() {
        setPbMinReps(5)
        store("one", 0, done(3, 30.0), done(5, 25.0), key = SQUAT)

        val records = records(SQUAT)

        assertThat(records.main?.value).isEqualTo(RecordValue(25.0, 5))
        assertThat(records[RecordType.E1RM]).isNotNull()
    }

    @Test
    fun aStoredDefaultMinimumOutOfRangeIsReadAsTheUsualOne() {
        store("synced", 0, done(5, 100.0), key = SQUAT)
        setPbMinReps(5)
        runBlocking(Dispatchers.IO) {
            val stored = checkNotNull(data.database.userPreferencesDao().findLive())
            data.database.userPreferencesDao().update(stored.copy(pbMinRepsDefault = 1_000))
        }

        assertThat(heaviest(SQUAT)).isNotNull()
    }

    @Test
    fun aDistanceTooShortForAPaceIsStillStoredAsItWas() {
        data.exerciseRepository.saveMovement(
            "run",
            "Running",
            NewExercise(muscleIds = listOf(defaultId("quads")), trackingType = TrackingType.Known.DISTANCE_DURATION),
        )
        data.awaitWrites()
        val key = RecordKey("run", null)
        val sprint =
            workoutSet(
                "",
                status = SetStatus.Known.COMPLETED,
                values = SetValues(distanceM = 0.05, durationSeconds = 600.0),
            )
        store("one", 0, sprint, key = key, trackingType = TrackingType.Known.DISTANCE_DURATION)

        val records = records(key)

        assertThat(records[RecordType.FASTEST_PACE]).isNull()
        assertThat(records[RecordType.LONGEST_DISTANCE]?.value).isEqualTo(RecordValue(distanceM = 0.05))
        val stored = data.database.openHelper.readableDatabase
        stored.query("SELECT distance_m, duration_seconds FROM workout_set WHERE id = 'one-0'").use {
            assertThat(it.moveToFirst()).isTrue()
            assertThat(it.getDouble(0)).isEqualTo(0.05)
            assertThat(it.getDouble(1)).isEqualTo(600.0)
        }
    }

    @Test
    fun anExerciseOrOptionThatIsGoneHasNoRecords() {
        store("one", 0, done(5, 100.0), key = RecordKey("press", "gone"))
        store("two", 1, done(5, 100.0), key = RecordKey("gone", null))

        assertThat(records(RecordKey("press", "gone")).all).isEmpty()
        assertThat(records(RecordKey("gone", null)).all).isEmpty()
    }

    @Test
    fun anUnknownTrackingTypeOrConventionHasNoRecordsAndOthersStillDo() {
        data.exerciseRepository.saveMovement("later", "Later", NewExercise(muscleIds = listOf(defaultId("chest"))))
        data.awaitWrites()
        data.update(checkNotNull(data.exerciseRow("later")).copy(trackingType = "later"))
        data.update(checkNotNull(data.optionRow("dumbbell")).copy(convention = "later"))
        val unknownType = RecordKey("later", null)
        store("one", 0, done(5, 100.0))
        store("two", 1, done(5, 50.0), key = DUMBBELL, convention = WeightConvention.Unknown("later"))
        store("three", 2, done(5, 60.0), key = unknownType, trackingType = TrackingType.Unknown("later"))

        val shown = timelines(BARBELL, DUMBBELL, unknownType)

        assertThat(shown.getValue(unknownType).current().all).isEmpty()
        assertThat(shown.getValue(DUMBBELL).current().all).isEmpty()
        assertThat(
            shown
                .getValue(BARBELL)
                .current()
                .main
                ?.value,
        ).isEqualTo(RecordValue(100.0, 5))
    }

    @Test
    fun theShownRecordFollowsTheLogAndOnlyChangedKeysAreWorkedOutAgain() =
        runBlocking {
            store("first", 0, done(5, 80.0))
            store("other", 0, done(5, 30.0), key = DUMBBELL)

            repository.observeTimelines(setOf(BARBELL, DUMBBELL)).test {
                val before = awaitHeaviest(80.0)

                // The query runs again, and finds the same rows.
                store("running", 1, done(5, 200.0), state = WorkoutState.Known.ACTIVE)
                expectNoEvents()

                store("synced", 2, done(5, 85.0))
                val after = awaitHeaviest(85.0)

                assertThat(after.getValue(BARBELL)).isNotSameInstanceAs(before.getValue(BARBELL))
                assertThat(after.getValue(DUMBBELL)).isSameInstanceAs(before.getValue(DUMBBELL))
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun whatIsWorkedOutIsSharedWhileObservedAndReleasedAfter() =
        runBlocking {
            store("first", 0, done(5, 80.0))
            var held: RecordTimeline? = null

            repository.observeTimelines(setOf(BARBELL)).test {
                held = awaitHeaviest(80.0).getValue(BARBELL)
                assertThat(repository.observeTimelines(setOf(BARBELL)).first().getValue(BARBELL))
                    .isSameInstanceAs(held)
                cancelAndIgnoreRemainingEvents()
            }

            val again = repository.observeTimelines(setOf(BARBELL)).first().getValue(BARBELL)
            assertThat(again).isNotSameInstanceAs(held)
        }
}
