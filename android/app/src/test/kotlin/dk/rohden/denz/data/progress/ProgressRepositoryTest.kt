package dk.rohden.denz.data.progress

import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.data.schedule.DayTicker
import dk.rohden.denz.data.schedule.ScheduleResumeEvents
import dk.rohden.denz.data.schedule.ScheduleZoneProvider
import dk.rohden.denz.data.workout.BodyweightLookup
import dk.rohden.denz.data.workout.BodyweightSource
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.Discard
import dk.rohden.denz.domain.workout.EditValues
import dk.rohden.denz.domain.workout.Finish
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.testing.LoggedExercise
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.WorkoutLog
import dk.rohden.denz.testing.loggedWorkout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

// A Sunday.
private val TODAY = Instant.parse("2027-01-10T12:00:00Z")
private val MONDAY = Instant.parse("2027-01-04T12:00:00Z")
private val SATURDAY = Instant.parse("2027-01-09T12:00:00Z")

@RunWith(RobolectricTestRunner::class)
class ProgressRepositoryTest {
    private val clock = MutableClock(TODAY)
    private val data = MasterDataFixture(clock)
    private val log = WorkoutLog(data.database, data.queue, clock)
    private val scope = CoroutineScope(SupervisorJob())
    private val bodyweight = MutableStateFlow(BodyweightLookup { _, _ -> null })
    private val firstDay = MutableStateFlow(DayOfWeek.MONDAY)
    private var resume: () -> Unit = {}
    private val repository =
        ProgressRepository(
            WorkoutAggregateStore(data.database.progressSetReader(), scope, Dispatchers.Default),
            data.exerciseRepository,
            object : BodyweightSource {
                override fun observeLookup() = bodyweight
            },
            DayTicker(
                ApplicationProvider.getApplicationContext(),
                clock,
                Dispatchers.Default,
                ScheduleZoneProvider { ZoneOffset.UTC },
                ScheduleResumeEvents {
                    resume = it
                    ({})
                },
            ),
            Dispatchers.Default,
        )

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        data.seed()
        add("press", "Chest Press", "chest", "triceps", "front_delts")
        add("pull", "Pull-up", "lats", convention = WeightConvention.Known.BODYWEIGHT)
        add("plank", "Plank", "abs", type = TrackingType.Known.DURATION)
        data.awaitWrites()
    }

    @After
    fun close() {
        scope.cancel()
        data.close()
        Dispatchers.resetMain()
    }

    private fun add(
        id: String,
        movement: String,
        vararg muscles: String,
        convention: WeightConvention.Known = WeightConvention.Known.TOTAL_INCL_BAR,
        type: TrackingType.Known = TrackingType.Known.REPS_WEIGHT,
    ) = data.exerciseRepository.saveMovement(
        id,
        movement,
        NewExercise(
            muscleIds = muscles.map(::defaultId),
            trackingType = type,
            options = listOf(NewOption("$id-option", equipmentId("barbell"), convention, 0)),
        ),
    )

    private val press = LoggedExercise("press", listOf(SetValues(10, 100.0)))

    private suspend fun store(
        id: String,
        startedAt: Instant = TODAY,
        vararg exercises: LoggedExercise = arrayOf(press),
    ) = log.store(loggedWorkout(id, startedAt, *exercises, zoneId = "UTC"))

    private fun ProgressData.volumes() = weekMuscles.muscles.map { Triple(it.muscle.name, it.volumeKg, it.sets) }

    private suspend fun ReceiveTurbine<ProgressData>.awaitUntil(matches: (ProgressData) -> Boolean): ProgressData {
        var shown = awaitItem()
        while (!matches(shown)) shown = awaitItem()
        return shown
    }

    private fun observed(block: suspend ReceiveTurbine<ProgressData>.() -> Unit) =
        runBlocking { repository.observe(firstDay).test { block() } }

    @Test
    fun theLastThirtyDaysGiveTheWorkoutsAndNamesForHighlights() {
        runBlocking {
            store("today")
            store("edge", TODAY.minus(java.time.Duration.ofDays(29)))
            store("older", TODAY.minus(java.time.Duration.ofDays(30)), LoggedExercise("pull", press.values))
        }
        observed {
            val lately = checkNotNull(awaitUntil { it.lately?.workoutDates?.size == 2 }.lately)

            assertThat(lately.today).isEqualTo(LocalDate.of(2027, 1, 10))
            assertThat(lately.workoutDates)
                .isEqualTo(mapOf("today" to LocalDate.of(2027, 1, 10), "edge" to LocalDate.of(2026, 12, 12)))
            assertThat(lately.names).isEqualTo(mapOf(RecordKey("press", null) to "Chest Press"))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun theWeekStartsAsTheRegionSaysAndFollowsAChangeOfRegion() {
        runBlocking {
            store("monday", MONDAY)
            store("saturday", SATURDAY)
            store("sunday")
        }
        observed {
            assertThat(awaitUntil { it.weekWorkouts == 3 }.volumes().first())
                .isEqualTo(Triple("Chest", 3000.0, 3))

            firstDay.value = DayOfWeek.SUNDAY

            assertThat(awaitUntil { it.weekWorkouts == 1 }.volumes().first())
                .isEqualTo(Triple("Chest", 1000.0, 1))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aNewWeekAtMidnightStartsEmpty() {
        runBlocking { store("sunday") }
        observed {
            awaitUntil { it.weekWorkouts == 1 }

            clock.now = Instant.parse("2027-01-11T00:00:01Z")
            resume()

            val monday = awaitUntil { it.weekWorkouts == 0 }
            assertThat(monday.hasWorkouts).isTrue()
            assertThat(monday.weekMuscles.muscles).isEmpty()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aWorkoutInProgressCountsOnceItIsFinished() {
        runBlocking {
            log.store(
                loggedWorkout(
                    "live",
                    TODAY,
                    press,
                    state = WorkoutState.Known.ACTIVE,
                    status = SetStatus.Known.PENDING,
                ),
            )
            log.edit("live", CompleteSet("live-0-0", SetValues(10, 100.0)))
        }
        observed {
            val before = awaitItem()
            assertThat(before.hasWorkouts).isFalse()
            assertThat(before.weekMuscles.muscles).isEmpty()

            log.edit("live", Finish(clock.instant()))

            assertThat(awaitUntil { it.hasWorkouts }.volumes().first()).isEqualTo(Triple("Chest", 1000.0, 1))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun theTotalsFollowFinishedEditedSyncedAndDiscardedWorkouts() {
        runBlocking { store("one") }
        observed {
            val first =
                awaitUntil {
                    it.totals
                        ?.allTime
                        ?.volume
                        ?.kilograms == 1000.0
                }
            assertThat(
                first.totals
                    ?.week
                    ?.volume
                    ?.kilograms,
            ).isEqualTo(1000.0)

            // As a workout of last month arrives from another device.
            store("synced", Instant.parse("2026-12-01T12:00:00Z"))
            val synced =
                awaitUntil {
                    it.totals
                        ?.allTime
                        ?.volume
                        ?.kilograms == 2000.0
                }
            assertThat(
                synced.totals
                    ?.month
                    ?.volume
                    ?.kilograms,
            ).isEqualTo(1000.0)

            clock.advance(java.time.Duration.ofMinutes(1))
            log.edit("one", EditValues("one-0-0", SetValues(10, 80.0)))
            awaitUntil {
                it.totals
                    ?.allTime
                    ?.volume
                    ?.kilograms == 1800.0
            }

            log.edit("one", Discard())
            awaitUntil {
                it.totals
                    ?.allTime
                    ?.volume
                    ?.kilograms == 1000.0
            }
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun volumeIsAttributedByTagRoleAndFollowsEditsTagsAndDiscards() {
        runBlocking { store("one") }
        observed {
            assertThat(awaitUntil { it.weekWorkouts == 1 }.volumes())
                .containsExactly(
                    Triple("Chest", 1000.0, 1),
                    Triple("Triceps", 500.0, 1),
                    Triple("Front delts", 250.0, 1),
                )

            clock.advance(java.time.Duration.ofMinutes(1))
            log.edit("one", EditValues("one-0-0", SetValues(10, 80.0)))
            awaitUntil { it.volumes().first() == Triple("Chest", 800.0, 1) }

            data.exerciseRepository.setMuscles("press", listOf(defaultId("chest"), defaultId("front_delts")))
            val retagged = awaitUntil { data -> data.weekMuscles.muscles.none { it.muscle.name == "Triceps" } }
            assertThat(retagged.volumes())
                .containsExactly(Triple("Chest", 800.0, 1), Triple("Front delts", 400.0, 1))

            log.edit("one", Discard())
            assertThat(awaitUntil { it.weekWorkouts == 0 }.weekMuscles.muscles).isEmpty()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun anArchivedGroupKeepsItsShareAndADeletedOneLeavesItsRoleToTheNext() {
        runBlocking { store("one") }
        data.archive("Triceps")
        observed {
            assertThat(awaitUntil { it.weekWorkouts == 1 }.volumes()[1]).isEqualTo(Triple("Triceps", 500.0, 1))

            data.delete("Chest")

            assertThat(awaitUntil { data -> data.weekMuscles.muscles.none { it.muscle.name == "Chest" } }.volumes())
                .containsExactly(Triple("Triceps", 1000.0, 1), Triple("Front delts", 500.0, 1))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun setsWithoutVolumeAreListedWithTheirSetCount() {
        runBlocking {
            store(
                "plank",
                exercises =
                    arrayOf(
                        LoggedExercise(
                            "plank",
                            List(3) { SetValues(durationSeconds = 60.0) },
                            trackingType = TrackingType.Known.DURATION,
                        ),
                    ),
            )
        }
        observed {
            assertThat(awaitUntil { it.weekWorkouts == 1 }.volumes()).containsExactly(Triple("Abs", 0.0, 3))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun bodyweightSetsCountInVolumeOnceABodyweightIsKnown() {
        runBlocking {
            store(
                "pulls",
                exercises =
                    arrayOf(
                        LoggedExercise("pull", listOf(SetValues(8)), WeightConvention.Known.BODYWEIGHT),
                    ),
            )
        }
        observed {
            val unknown = awaitUntil { it.weekWorkouts == 1 }
            assertThat(unknown.volumes()).containsExactly(Triple("Lats", 0.0, 1))
            assertThat(unknown.weekMuscles.needsBodyweight).isTrue()

            bodyweight.value = BodyweightLookup { _, _ -> 80.0 }

            val known = awaitUntil { it.volumes() == listOf(Triple("Lats", 640.0, 1)) }
            assertThat(known.weekMuscles.needsBodyweight).isFalse()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun theFiveMostRecentlyTrainedKeysAreListedNewestFirstWithEquipmentApart() {
        val ids = listOf("a", "b", "c", "d", "e")
        ids.forEach { add(it, "Exercise $it", "chest") }
        data.awaitWrites()
        runBlocking {
            ids.forEachIndexed { index, id ->
                store(
                    id,
                    MONDAY.plusSeconds(index * 3600L),
                    LoggedExercise(id, listOf(SetValues(5, 50.0)), optionId = "$id-option"),
                )
            }
            store("latest", SATURDAY, LoggedExercise("a", listOf(SetValues(5, 50.0)), optionId = "other-option"))
        }
        observed {
            val recent = checkNotNull(awaitUntil { it.recent?.size == 5 }.recent)

            assertThat(recent.map { it.key.exerciseId to it.key.optionId })
                .containsExactly(
                    "a" to "other-option",
                    "e" to "e-option",
                    "d" to "d-option",
                    "c" to "c-option",
                    "b" to "b-option",
                )
            assertThat(recent[1].name).isEqualTo("Barbell Exercise e")
            assertThat(recent.first().lastTrained).isEqualTo(java.time.LocalDate.of(2027, 1, 9))
            cancelAndIgnoreRemainingEvents()
        }
    }

    private suspend fun ReceiveTurbine<TrainedHistory>.awaitHistory(
        matches: (TrainedHistory) -> Boolean,
    ): TrainedHistory {
        var shown = awaitItem()
        while (!matches(shown)) shown = awaitItem()
        return shown
    }

    @Test
    fun theHistoryListsEveryKeyWithAWorkingSetNewestFirstWithWhatItIsSearchedBy() {
        val warmUp = press.copy(exerciseId = "plank", values = listOf(SetValues(5, 20.0)), optionId = "plank-option")
        runBlocking {
            store("old", MONDAY, LoggedExercise("pull", listOf(SetValues(8)), optionId = "pull-option"))
            log.store(
                loggedWorkout("new", SATURDAY, press.copy(optionId = "press-option"), warmUp, zoneId = "UTC")
                    .let { workout ->
                        val entries = workout.exercises
                        workout.copy(
                            exercises =
                                listOf(
                                    entries[0],
                                    entries[1].copy(
                                        sets = entries[1].sets.map { it.copy(kind = SetKind.Known.WARMUP) },
                                    ),
                                ),
                        )
                    },
            )
        }
        data.archive("Triceps")
        data.exerciseRepository.setArchived("pull", true)
        data.awaitWrites()
        runBlocking {
            repository.observeHistory().test {
                val history = awaitHistory { it.complete && it.exercises.size == 2 }

                assertThat(history.exercises.map { it.key.exerciseId }).containsExactly("press", "pull")
                val first = history.exercises.first()
                assertThat(first.name).isEqualTo("Barbell Chest Press")
                assertThat(first.nameParts).containsExactly("Barbell Chest Press", "Barbell")
                assertThat(first.muscles.map { it.name }).containsExactly("Chest", "Triceps", "Front delts")
                assertThat(first.equipment?.name).isEqualTo("Barbell")
                assertThat(first.lastTrained).isEqualTo(java.time.LocalDate.of(2027, 1, 9))
                assertThat(history.exercises[1].name).isEqualTo("Barbell Pull-up")
                cancelAndIgnoreRemainingEvents()
            }
        }
        observed {
            val recent = checkNotNull(awaitUntil { it.recent?.size == 2 }.recent)
            assertThat(recent.map { it.key.exerciseId }).containsExactly("press", "pull")
            cancelAndIgnoreRemainingEvents()
        }
    }
}
