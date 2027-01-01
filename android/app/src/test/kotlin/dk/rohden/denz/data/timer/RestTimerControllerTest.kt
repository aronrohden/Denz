package dk.rohden.denz.data.timer

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.AutoFinish
import dk.rohden.denz.domain.workout.AutoFinishReason
import dk.rohden.denz.domain.workout.CompleteSet
import dk.rohden.denz.domain.workout.Discard
import dk.rohden.denz.domain.workout.Finish
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.SkipSet
import dk.rohden.denz.domain.workout.UndoComplete
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutEdit
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import dk.rohden.denz.testing.restEntry
import dk.rohden.denz.testing.restWorkout
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration

/** When a rest timer starts and ends, over the real store and storage. */
@RunWith(RobolectricTestRunner::class)
class RestTimerControllerTest {
    private val clock = MutableClock(NOW)
    private val data = MasterDataFixture(clock)
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)
    private val store = workouts.store
    private val rest get() = workouts.rest

    @Before
    fun seed() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        data.addChestExercise("fly", "Chest fly", equipment = "dumbbell")
    }

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun start(vararg exercises: WorkoutExercise) =
        start(restWorkout(workouts.await { workouts.installId.get() }, *exercises))

    private fun start(workout: Workout) {
        workouts.await { store.start(workout).await() }
        val ids = workout.exercises.mapTo(mutableSetOf()) { it.exerciseId }
        val stored = data.library().exercises.map { it.id }
        harness.awaitTrue { workouts.restInfo.info.value.keys == ids.filterTo(mutableSetOf()) { it in stored } }
    }

    private fun complete(setId: String) {
        store.apply(CompleteSet(setId, SetValues(reps = 8, weightKg = 60.0)))
        harness.runCurrent()
    }

    private fun timer(): RestTimer? = rest.state.value

    private fun lengthAfter(setId: String): Int? {
        complete(setId)
        return timer()?.lengthSeconds
    }

    @Test
    fun theExerciseDefaultStartsATimerAtTheCompletionTime() {
        start(restEntry("press", 90.0, 90.0, 90.0))

        complete("press-1")

        assertThat(timer()).isEqualTo(
            RestTimer("press-1:${NOW.toEpochMilli()}", "resting", "press-1", NOW, NOW.plusSeconds(90), 90),
        )
    }

    @Test
    fun aPerSetOverrideCountsForItsSet() {
        start(restEntry("press", 90.0, 180.0, 90.0))
        complete("press-1")

        assertThat(lengthAfter("press-2")).isEqualTo(180)
    }

    @Test
    fun aQuickWorkoutUsesTheExercisesCurrentDefault() {
        data.exerciseRepository.setCooldown("press", 120)
        data.awaitWrites()
        start(restEntry("press", null, null))
        harness.awaitTrue {
            workouts.restInfo.info.value["press"]
                ?.cooldownSeconds == 120.0
        }

        assertThat(lengthAfter("press-1")).isEqualTo(120)
    }

    @Test
    fun aMissingExerciseWithoutACooldownRestsNinetySeconds() {
        data.deleteExercise("press")
        start(restEntry("press", null, null))

        assertThat(lengthAfter("press-1")).isEqualTo(90)
    }

    @Test
    fun aCooldownOfZeroStartsNoTimer() {
        start(restEntry("press", 0.0, 90.0))

        assertThat(lengthAfter("press-1")).isNull()
    }

    @Test
    fun aWarmUpSetRestsLikeAWorkingSet() {
        start(restEntry("press", 45.0, 90.0, warmUpFirst = true))

        assertThat(lengthAfter("press-1")).isEqualTo(45)
    }

    @Test
    fun theLastSetOfAnExerciseRestsWhenTheNextSharesAMuscle() {
        start(restEntry("press", 75.0), restEntry("fly", 90.0, position = 1))

        assertThat(lengthAfter("press-1")).isEqualTo(75)
    }

    @Test
    fun aMuscleSharedThroughATertiaryTagRests() {
        data.exerciseRepository.setMuscles("press", listOf("chest", "quads", "triceps").map(::defaultId))
        data.exerciseRepository.setMuscles("fly", listOf(defaultId("triceps")))
        data.awaitWrites()
        start(restEntry("press", 75.0), restEntry("fly", 90.0, position = 1))
        harness.awaitTrue {
            workouts.restInfo.info.value["press"]
                ?.muscleIds
                ?.size == 3
        }

        assertThat(lengthAfter("press-1")).isEqualTo(75)
    }

    @Test
    fun noRestWhenTheNextExerciseSharesNoMuscle() {
        data.exerciseRepository.setMuscles("fly", listOf(defaultId("quads")))
        data.awaitWrites()
        start(restEntry("press", 90.0), restEntry("fly", 90.0, position = 1))

        assertThat(lengthAfter("press-1")).isNull()
        assertThat(store.active.value?.currentSetId).isEqualTo("fly-1")
    }

    @Test
    fun noRestWhenTheNextExerciseHasNoTags() {
        data.exerciseRepository.setMuscles("fly", emptyList())
        data.awaitWrites()
        start(restEntry("press", 90.0), restEntry("fly", 90.0, position = 1))

        assertThat(lengthAfter("press-1")).isNull()
    }

    @Test
    fun noRestAfterTheLastSetOfTheWorkout() {
        start(restEntry("press", 90.0))

        assertThat(lengthAfter("press-1")).isNull()
        assertThat(store.active.value?.currentSetId).isNull()
    }

    @Test
    fun undoingTheSetOfTheRestCancelsItAndUndoingAnotherDoesNot() {
        start(restEntry("press", 90.0, 90.0, 90.0))
        complete("press-1")
        complete("press-2")

        store.apply(UndoComplete("press-1"))
        harness.runCurrent()
        assertThat(timer()?.setId).isEqualTo("press-2")

        store.apply(UndoComplete("press-2"))
        harness.runCurrent()
        assertThat(timer()).isNull()
    }

    @Test
    fun finishingTheWorkoutCancelsTheRest() = assertCancelledBy(Finish())

    @Test
    fun discardingTheWorkoutCancelsTheRest() = assertCancelledBy(Discard())

    @Test
    fun autoFinishingTheWorkoutCancelsTheRest() = assertCancelledBy(AutoFinish(NOW, AutoFinishReason.Known.INACTIVITY))

    private fun assertCancelledBy(edit: WorkoutEdit) {
        start(restEntry("press", 90.0, 90.0))
        complete("press-1")
        assertThat(timer()).isNotNull()

        store.apply(edit)
        harness.runCurrent()

        assertThat(timer()).isNull()
    }

    @Test
    fun skippingASetKeepsTheRestCounting() {
        start(restEntry("press", 90.0, 90.0, 90.0))
        complete("press-1")
        val running = timer()
        clock.advance(Duration.ofSeconds(40))

        store.apply(SkipSet(setOf("press-2")))
        harness.runCurrent()

        assertThat(timer()).isEqualTo(running)
        assertThat(rest.millisLeft(checkNotNull(running))).isEqualTo(50_000)
    }

    @Test
    fun anotherCompletedSetReplacesTheTimerAndOneThatCallsForNoRestEndsIt() {
        start(restEntry("press", 90.0, 60.0, 0.0, 90.0))

        runBlocking {
            rest.state.test {
                assertThat(awaitItem()).isNull()
                complete("press-1")
                assertThat(awaitItem()?.setId).isEqualTo("press-1")
                complete("press-2")
                assertThat(awaitItem()?.lengthSeconds).isEqualTo(60)
                complete("press-3")
                assertThat(awaitItem()).isNull()
                expectNoEvents()
            }
        }
    }

    @Test
    fun skipEndsTheRestAndSkipByIdOnlyThatRest() {
        start(restEntry("press", 90.0, 90.0, 90.0))
        complete("press-1")

        rest.skipIfId("press-1:0")
        assertThat(timer()).isNotNull()
        rest.skipIfId(checkNotNull(timer()).id)
        assertThat(timer()).isNull()

        complete("press-2")
        rest.skip()
        assertThat(timer()).isNull()
    }

    @Test
    fun extendingAddsThirtySecondsUpToTenMinutes() {
        start(restEntry("press", 90.0, 600.0, 90.0))
        complete("press-1")
        clock.advance(Duration.ofSeconds(70))

        rest.extendBy30()
        rest.extendBy30()
        assertThat(rest.millisLeft(checkNotNull(timer()))).isEqualTo(80_000)

        complete("press-2")
        clock.now = NOW.plusSeconds(15)
        rest.extendBy30()
        assertThat(rest.millisLeft(checkNotNull(timer()))).isEqualTo(600_000)
    }

    @Test
    fun theRestIsGoneWhenItsTimeIsUp() {
        start(restEntry("press", 90.0, 90.0))
        complete("press-1")

        clock.advance(Duration.ofSeconds(89))
        harness.advanceBy(90_000)
        assertThat(timer()).isNotNull()

        clock.advance(Duration.ofSeconds(1))
        harness.advanceBy(1_000)
        assertThat(timer()).isNull()
    }

    @Test
    fun aWorkoutOfAnotherInstallRunsNoTimerUntilASetIsCompletedAfterContinueHere() {
        val elsewhere = restWorkout("tablet", restEntry("press", 90.0, 90.0, 90.0))
        workouts.await { workouts.writer.insert(elsewhere, workouts.writer.nextSequence()).await() }
        workouts.await { store.ensureLoaded() }
        complete("press-1")
        assertThat(store.active.value).isNull()
        assertThat(timer()).isNull()

        workouts.await { store.takeOver(elsewhere) }
        harness.awaitTrue {
            store.active.value != null &&
                workouts.restInfo.info.value
                    .isNotEmpty()
        }
        assertThat(timer()).isNull()

        complete("press-1")
        assertThat(timer()?.setId).isEqualTo("press-1")
    }

    @Test
    fun aWorkoutTakenOverElsewhereLosesItsTimer() {
        start(restEntry("press", 90.0, 90.0))
        complete("press-1")
        data.awaitWrites()

        val log = checkNotNull(workouts.stored("resting")).log
        workouts.await { data.database.workoutDao().update(log.copy(ownerInstallId = "tablet")) }

        harness.awaitTrue { timer() == null }
    }
}
