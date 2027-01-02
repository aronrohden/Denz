package dk.rohden.denz.data.progress

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.data.records.RecordsRepository
import dk.rohden.denz.data.workout.BodyweightLookup
import dk.rohden.denz.data.workout.BodyweightSource
import dk.rohden.denz.domain.progress.TrendMetric
import dk.rohden.denz.domain.progress.TrendPoint
import dk.rohden.denz.domain.progress.TrendSeries
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.workout.Discard
import dk.rohden.denz.domain.workout.EditValues
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.testing.LoggedExercise
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.WorkoutLog
import dk.rohden.denz.testing.loggedWorkout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.Instant

private val FIRST = Instant.parse("2027-01-04T12:00:00Z")
private val SECOND = Instant.parse("2027-01-06T12:00:00Z")
private val PRESS_KEY = RecordKey("press", "press-option")

@RunWith(RobolectricTestRunner::class)
class TrendRepositoryTest {
    private val clock = MutableClock(Instant.parse("2027-01-10T12:00:00Z"))
    private val data = MasterDataFixture(clock)
    private val log = WorkoutLog(data.database, data.queue, clock)
    private val repository =
        TrendRepository(
            data.database.progressSetReader(),
            data.exerciseRepository,
            RecordsRepository(data.database, data.exerciseRepository, Dispatchers.Default),
            object : BodyweightSource {
                override fun observeLookup() = MutableStateFlow(BodyweightLookup { _, _ -> null })
            },
            Dispatchers.Default,
        )

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        data.seed()
        data.addChestExercise("press", "Bench press")
        data.addChestExercise("fly", "Fly")
    }

    @After
    fun close() {
        data.close()
        Dispatchers.resetMain()
    }

    private suspend fun store(
        id: String,
        startedAt: Instant,
        weightKg: Double,
        exerciseId: String = "press",
        state: WorkoutState = WorkoutState.Known.COMPLETED,
    ) = log.store(
        loggedWorkout(
            id,
            startedAt,
            LoggedExercise(exerciseId, listOf(SetValues(5, weightKg)), optionId = "$exerciseId-option"),
            state = state,
            zoneId = "UTC",
        ),
    )

    private fun TrendData.topSets(): List<TrendPoint> =
        TrendSeries.of(TrendMetric.TOP_SET, checkNotNull(setup), sets, timeline) { _, _ -> null }

    private fun TrendData.values() = topSets().map { it.value to it.isRecord }

    private suspend fun ReceiveTurbine<TrendData>.awaitValues(vararg wanted: Pair<Double, Boolean>): TrendData {
        var shown = awaitItem()
        while (shown.values() != wanted.toList()) shown = awaitItem()
        return shown
    }

    private fun observed(
        key: RecordKey = PRESS_KEY,
        block: suspend ReceiveTurbine<TrendData>.() -> Unit,
    ) = runBlocking { repository.observeTrend(key).test { block() } }

    @Test
    fun onlyFinishedWorkoutsOfTheExerciseAndOptionCount() {
        runBlocking {
            store("first", FIRST, 100.0)
            store("other", SECOND, 60.0, exerciseId = "fly")
            store("live", SECOND.plusSeconds(1), 200.0, state = WorkoutState.Known.ACTIVE)
        }
        observed {
            val shown = awaitValues(100.0 to false)
            assertThat(shown.name).isEqualTo("Barbell Bench press")
            assertThat(shown.sets.map { it.set.workoutId }).containsExactly("first")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun anEditedSyncedOrDiscardedWorkoutUpdatesPointsAndRecords() {
        runBlocking {
            store("first", FIRST, 100.0)
            store("second", SECOND, 105.0)
        }
        observed {
            awaitValues(100.0 to false, 105.0 to true)

            clock.advance(Duration.ofMinutes(1))
            log.edit("second", EditValues("second-0-0", SetValues(5, 100.0)))
            awaitValues(100.0 to false, 100.0 to false)

            // As a workout of another device arrives.
            store("third", SECOND.plusSeconds(3600), 110.0)
            awaitValues(100.0 to false, 100.0 to false, 110.0 to true)

            log.edit("third", Discard())
            awaitValues(100.0 to false, 100.0 to false)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aRaisedThresholdTakesAwayRecordsAndTheirPoints() {
        runBlocking {
            store("first", FIRST, 100.0)
            store("second", SECOND, 105.0)
        }
        observed {
            awaitValues(100.0 to false, 105.0 to true)

            data.optionRepository.setPbMinReps("press-option", 8)

            var shown = awaitItem()
            while (shown.values().isNotEmpty()) shown = awaitItem()
            assertThat(shown.timeline.events.filter { it.type.name == "HEAVIEST" }).isEmpty()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun anExerciseThatIsNotKnownKeepsItsTrendWithoutAName() {
        runBlocking { store("gone", FIRST, 100.0, exerciseId = "gone") }
        observed(RecordKey("gone", "gone-option")) {
            val shown = awaitValues(100.0 to false)
            assertThat(shown.name).isNull()
            cancelAndIgnoreRemainingEvents()
        }
    }
}
