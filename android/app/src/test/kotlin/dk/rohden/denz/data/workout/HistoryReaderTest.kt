package dk.rohden.denz.data.workout

import assertk.assertThat
import assertk.assertions.any
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.containsOnly
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.workout.HistoryKey
import dk.rohden.denz.domain.workout.HistorySummary
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WORKOUT_START
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.domain.workout.activeWorkout
import dk.rohden.denz.domain.workout.workoutExercise
import dk.rohden.denz.domain.workout.workoutSet
import dk.rohden.denz.testing.MasterDataFixture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration

private val BARBELL = HistoryKey("press", "barbell")
private val DUMBBELL = HistoryKey("press", "dumbbell")

/** History over real storage: which workouts count, per exercise and equipment. */
@RunWith(RobolectricTestRunner::class)
class HistoryReaderTest {
    private val queries = mutableListOf<String>()
    private val data = MasterDataFixture(onQuery = { synchronized(queries) { queries += it } })
    private val reader = HistoryReader(data.database, Dispatchers.Unconfined)

    @After
    fun close() = data.close()

    private fun done(
        reps: Int,
        kilograms: Double = 60.0,
        kind: SetKind = SetKind.Known.WORKING,
    ) = workoutSet("", status = SetStatus.Known.COMPLETED, kind = kind, values = SetValues(reps, kilograms))

    private fun skipped() = workoutSet("", status = SetStatus.Known.SKIPPED)

    /** A workout [day] days after the first one, with one exercise. */
    private fun store(
        id: String,
        day: Long,
        vararg sets: WorkoutSet,
        key: HistoryKey = BARBELL,
        state: WorkoutState = WorkoutState.Known.COMPLETED,
        discarded: Boolean = false,
        planned: String? = key.optionId,
    ) {
        val entry =
            workoutExercise(
                "$id-entry",
                0,
                *Array(sets.size) { sets[it].copy(id = "$id-$it", position = it) },
            ).copy(exerciseId = key.exerciseId, optionId = key.optionId, plannedOptionId = planned)
        val startedAt = WORKOUT_START.plus(Duration.ofDays(day))
        val workout =
            activeWorkout(entry).copy(
                id = id,
                state = state,
                startedAt = startedAt,
                discardedAt = startedAt.takeIf { discarded },
            )
        runBlocking {
            data.database.workoutDao().insert(workout.toLogEntity(startedAt))
            data.database.workoutDao().insertExercises(listOf(entry.toEntity(id, startedAt)))
            data.database.workoutDao().insertSets(entry.sets.map { it.toEntity(id, entry.id, startedAt) })
        }
    }

    private fun read(
        vararg keys: HistoryKey,
        current: String = "current",
    ): Map<HistoryKey, HistorySummary> = runBlocking { reader.observe(keys.toSet(), current).first() }

    private fun lastResult(current: String = "current") = read(BARBELL, current = current).getValue(BARBELL).lastResult

    @Test
    fun theMostRecentFinishedWorkoutGivesTheLastResult() {
        store("thursday", 3, done(8, 62.5), done(8, 62.5), done(8, 62.5))
        store("monday", 0, done(8), done(8), done(8))

        assertThat(lastResult()).containsExactly(*Array(3) { SetValues(8, 62.5) })
    }

    @Test
    fun eachEquipmentHasItsOwnHistory() {
        store("week-ago", 0, done(8, 60.0))
        store("today", 7, done(10, 26.0), key = DUMBBELL)

        val history = read(BARBELL, DUMBBELL)

        assertThat(history.getValue(BARBELL).lastResult).containsExactly(SetValues(8, 60.0))
        assertThat(history.getValue(DUMBBELL).lastResult).containsExactly(SetValues(10, 26.0))
    }

    @Test
    fun aWorkoutWithOnlySkippedSetsIsPassedOver() {
        store("before", 0, done(8))
        store("latest", 1, skipped(), skipped())

        assertThat(lastResult()).containsExactly(SetValues(8, 60.0))
    }

    @Test
    fun onlyFinishedWorkoutsOtherThanTheCurrentOneCount() {
        store("auto", 0, done(5), state = WorkoutState.Known.AUTO_FINISHED)
        store("active", 1, done(1), state = WorkoutState.Known.ACTIVE)
        store("unknown", 2, done(2), state = WorkoutState.Unknown("later"))
        store("discarded", 3, done(3), discarded = true)
        store("current", 4, done(4))

        val history = read(BARBELL).getValue(BARBELL)

        assertThat(history.completed).containsOnly(SetValues(5, 60.0))
        assertThat(history.lastResult).containsExactly(SetValues(5, 60.0))
    }

    @Test
    fun warmUpsNeverCount() {
        store(
            "squat",
            0,
            done(5, 120.0, SetKind.Known.WARMUP),
            workoutSet("", status = SetStatus.Known.SKIPPED, kind = SetKind.Known.WARMUP),
            done(5, 100.0),
        )

        val history = read(BARBELL).getValue(BARBELL)

        assertThat(history.completed).containsOnly(SetValues(5, 100.0))
        assertThat(history.lastWorkout.map { it.status }).containsExactly(SetStatus.Known.COMPLETED)
    }

    @Test
    fun aKeyNeverDoneHasAnEmptyHistory() {
        store("skipped", 0, skipped())

        val history = read(BARBELL, DUMBBELL)

        assertThat(history.getValue(BARBELL).everDone).isFalse()
        assertThat(history.getValue(DUMBBELL).everDone).isFalse()
        assertThat(history.getValue(DUMBBELL).lastResult).isEmpty()
    }

    @Test
    fun aTargetAppliesOnlyToThePlannedEquipment() {
        store("planned", 0, done(6))
        store("swapped", 1, done(6), key = DUMBBELL, planned = "barbell")

        val history = read(BARBELL, DUMBBELL)

        assertThat(
            history
                .getValue(BARBELL)
                .lastWorkout
                .single()
                .targets.reps,
        ).isEqualTo(8)
        assertThat(
            history
                .getValue(DUMBBELL)
                .lastWorkout
                .single()
                .targets,
        ).isEqualTo(SetValues())
    }

    @Test
    fun oneIndexedQueryReadsAllTheKeys() {
        store("first", 0, done(8))
        store("other", 1, done(8), key = HistoryKey("fly", "cable"))
        synchronized(queries) { queries.clear() }

        read(BARBELL, DUMBBELL, HistoryKey("fly", "cable"))

        val selects = synchronized(queries) { queries.filter { "workout_" in it } }
        assertThat(selects).hasSize(1)
        val plan = mutableListOf<String>()
        data.database.openHelper.readableDatabase
            .query("EXPLAIN QUERY PLAN ${selects.single()}", arrayOfNulls<Any>(selects.single().count { it == '?' }))
            .use { cursor ->
                while (cursor.moveToNext()) plan += cursor.getString(cursor.getColumnIndexOrThrow("detail"))
            }
        assertThat(plan).any { it.contains("index_workout_exercise_exercise_id") }
        assertThat(plan.any { it.startsWith("SCAN") }).isFalse()
        assertThat(plan.isNotEmpty()).isTrue()
    }
}
