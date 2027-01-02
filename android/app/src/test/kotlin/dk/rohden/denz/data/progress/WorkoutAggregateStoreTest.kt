package dk.rohden.denz.data.progress

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.Discard
import dk.rohden.denz.domain.workout.EditValues
import dk.rohden.denz.domain.workout.Finish
import dk.rohden.denz.domain.workout.Restore
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.testing.LoggedExercise
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.RecordingSetReader
import dk.rohden.denz.testing.START
import dk.rohden.denz.testing.WorkoutLog
import dk.rohden.denz.testing.loggedWorkout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
class WorkoutAggregateStoreTest {
    private val clock = MutableClock()
    private val data = MasterDataFixture(clock)
    private val log = WorkoutLog(data.database, data.queue, clock)
    private val reader = RecordingSetReader(data.database.progressSetReader())
    private val scopes = mutableListOf<CoroutineScope>()
    private val store = newStore(reader)

    @After
    fun close() {
        scopes.forEach { it.cancel() }
        data.close()
    }

    private fun newStore(reader: ProgressSetReader = data.database.progressSetReader()): WorkoutAggregateStore {
        val scope = CoroutineScope(SupervisorJob()).also { scopes += it }
        return WorkoutAggregateStore(reader, scope, Dispatchers.Default)
    }

    private fun workout(
        id: String,
        day: Long = 0,
        kilograms: Double = 100.0,
        state: WorkoutState = WorkoutState.Known.COMPLETED,
        status: SetStatus = SetStatus.Known.COMPLETED,
    ) = loggedWorkout(
        id,
        START.plus(Duration.ofDays(day)),
        LoggedExercise("press", listOf(SetValues(5, kilograms))),
        state = state,
        status = status,
    )

    private fun AggregateSnapshot.ids() = workouts.map { it.id }

    private fun AggregateSnapshot.kilograms(id: String) = workouts.single { it.id == id }.volume(null).kilograms

    private suspend fun ReceiveTurbine<AggregateSnapshot>.awaitUntil(
        matches: (AggregateSnapshot) -> Boolean,
    ): AggregateSnapshot {
        var snapshot = awaitItem()
        while (!matches(snapshot)) snapshot = awaitItem()
        return snapshot
    }

    @Test
    fun onlyFinishedAndAutoFinishedWorkoutsCountAndAnActiveOneOnceItIsFinished() =
        runBlocking {
            log.store(workout("done", 2))
            log.store(workout("auto", 1, state = WorkoutState.Known.AUTO_FINISHED))
            log.store(workout("active", 3, state = WorkoutState.Known.ACTIVE, status = SetStatus.Known.PENDING))
            log.edit("active", CompleteSet("active-0-0", SetValues(5, 100.0)))

            store.snapshots.test {
                assertThat(awaitUntil { it.complete }.ids()).containsExactly("done", "auto")

                log.edit("active", Finish(clock.instant()))

                val finished = awaitUntil { "active" in it.ids() }
                assertThat(finished.kilograms("active")).isEqualTo(500.0)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun aDiscardedWorkoutIsDroppedAndComesBackWhenRestored() =
        runBlocking {
            log.store(workout("one"))
            log.store(workout("two", 1))

            store.snapshots.test {
                awaitUntil { it.ids().size == 2 }

                log.edit("two", Discard())
                assertThat(awaitUntil { it.ids().size == 1 }.ids()).containsExactly("one")

                log.edit("two", Restore)
                assertThat(awaitUntil { it.ids().size == 2 }.kilograms("two")).isEqualTo(500.0)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun anEditReadsOnlyThatWorkoutAgain() =
        runBlocking {
            log.store(workout("one"))
            log.store(workout("two", 1))

            store.snapshots.test {
                awaitUntil { it.ids().size == 2 }
                reader.read.clear()
                clock.advance(Duration.ofMinutes(1))

                log.edit("one", EditValues("one-0-0", SetValues(5, 60.0)))

                awaitUntil { it.kilograms("one") == 300.0 }
                assertThat(reader.read.toList()).containsExactly(listOf("one"))
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun afterAnEditInALongHistoryOnlyTheRowsOfThatWorkoutAreRead() =
        runBlocking {
            repeat(450) { log.store(workout("w$it", -it.toLong())) }

            store.snapshots.test {
                awaitUntil { it.complete }
                reader.rows.clear()
                clock.advance(Duration.ofMinutes(1))

                log.edit("w300", EditValues("w300-0-0", SetValues(5, 60.0)))

                awaitUntil { it.kilograms("w300") == 300.0 }
                assertThat(reader.rows.map { it.workoutId }).containsExactly("w300")
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun aSetDoneInTheLiveWorkoutReadsNothingAgain() =
        runBlocking {
            log.store(workout("done"))
            log.store(workout("live", 1, state = WorkoutState.Known.ACTIVE, status = SetStatus.Known.PENDING))

            store.snapshots.test {
                val before = awaitUntil { it.complete && it.ids().isNotEmpty() }
                reader.read.clear()

                log.edit("live", CompleteSet("live-0-0", SetValues(5, 100.0)))

                assertThat(awaitItem()).isEqualTo(before)
                assertThat(reader.read.toList()).isEmpty()
                cancelAndIgnoreRemainingEvents()
            }
        }

    // As sync stores rows that arrive: written straight to the tables, with their times from the other device.
    @Test
    fun rowsInsertedBySyncAreReadAndTombstonedRowsTakenOut() =
        runBlocking {
            log.store(workout("one"))

            store.snapshots.test {
                awaitUntil { it.ids().size == 1 }

                log.store(workout("arrived", -30))
                awaitUntil { "arrived" in it.ids() }
                val sets =
                    data.database
                        .workoutDao()
                        .findIncludingDeleted("arrived")!!
                        .sets
                data.database.workoutDao().updateSets(
                    sets.map { it.copy(deletedAt = START, localRevision = it.localRevision + 1) },
                )

                awaitUntil { snapshot -> snapshot.workouts.any { it.id == "arrived" && it.perExercise.isEmpty() } }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun theNewestAreReadFirstAndTellFromWhichDateEverythingIsRead() =
        runBlocking {
            repeat(450) { log.store(workout("w$it", -it.toLong())) }

            store.snapshots.test {
                val first = awaitItem()

                assertThat(first.complete).isFalse()
                assertThat(first.ids()).isEqualTo(List(200) { "w$it" })
                val oldestRead = first.workouts.last().localDate
                assertThat(first.coveredFrom).isEqualTo(oldestRead)
                assertThat(first.covers(oldestRead)).isTrue()
                assertThat(first.covers(oldestRead.minusDays(1))).isFalse()
                val all = awaitUntil { it.complete }
                assertThat(all.ids().size).isEqualTo(450)
                assertThat(all.covers(oldestRead.minusYears(5))).isTrue()
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun aHistoryWithoutWorkoutsIsCompleteAtOnce() =
        runBlocking {
            assertThat(store.snapshots.first()).isEqualTo(AggregateSnapshot(emptyList(), null, complete = true))
        }

    @Test
    fun theIncrementalSumsEqualAFullRebuildAfterRandomChanges() =
        runBlocking {
            val random = Random(7)
            val stored = mutableListOf<String>()
            val discarded = mutableListOf<String>()
            store.snapshots.test {
                repeat(40) { step ->
                    clock.advance(Duration.ofMinutes(1))
                    val choice = random.nextInt(4)
                    when {
                        stored.isEmpty() || choice == 0 -> {
                            val id = "w$step"
                            log.store(workout(id, -random.nextLong(60), random.nextInt(1, 100).toDouble()))
                            stored += id
                        }

                        choice == 1 -> {
                            val id = stored.random(random)
                            log.edit(id, EditValues("$id-0-0", SetValues(random.nextInt(1, 10), 50.0)))
                        }

                        choice == 2 -> {
                            val id = stored.random(random)
                            stored -= id
                            discarded += id
                            log.edit(id, Discard())
                        }

                        else -> {
                            discarded.removeLastOrNull()?.let {
                                log.edit(it, Restore)
                                stored += it
                            }
                        }
                    }
                    val rebuilt = newStore().snapshots.first { it.complete }
                    assertThat(rebuilt.ids(), "step $step").containsExactlyInAnyOrder(*stored.toTypedArray())
                    // Times out when the incremental sums never come to equal the rebuilt ones.
                    while (store.snapshots.first() != rebuilt) awaitItem()
                }
                cancelAndIgnoreRemainingEvents()
            }
        }
}
