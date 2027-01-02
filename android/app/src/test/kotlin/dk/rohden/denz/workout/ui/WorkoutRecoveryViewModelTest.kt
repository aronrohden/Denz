package dk.rohden.denz.workout.ui

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.data.gym.GymWeights
import dk.rohden.denz.data.program.start
import dk.rohden.denz.data.recovery.ProjectedSession
import dk.rohden.denz.data.recovery.ProjectedSessionsSource
import dk.rohden.denz.data.workout.ClosedWorkouts
import dk.rohden.denz.data.workout.HistoryReader
import dk.rohden.denz.data.workout.MachineNoteRepository
import dk.rohden.denz.data.workout.toEntity
import dk.rohden.denz.data.workout.toLogEntity
import dk.rohden.denz.data.workout.toWorkout
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.recovery.PlannedRecoverySession
import dk.rohden.denz.domain.recovery.RecoveryCandidate
import dk.rohden.denz.domain.recovery.RecoveryExecutionCheck
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.domain.workout.WorkoutState
import dk.rohden.denz.domain.workout.activeWorkout
import dk.rohden.denz.domain.workout.workoutExercise
import dk.rohden.denz.sync.data.UndoWindow
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.setRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.LocalDate
import java.util.Locale

/** The recovery warnings of added and replaced exercises. */
@RunWith(RobolectricTestRunner::class)
class WorkoutRecoveryViewModelTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)
    private lateinit var viewModel: WorkoutViewModel
    private lateinit var workoutId: String

    private val state get() = viewModel.uiState.value

    @Before
    fun library() {
        data.seed()
        data.useWeightUnit(WeightUnit.KG)
        data.addChestExercise("press", "Chest Press")
        data.addChestExercise("fly", "Chest fly")
    }

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun trainedChestHoursAgo(hours: Long) {
        val set = WorkoutSet("earlier-set", 0, SetKind.Known.WORKING, SetStatus.Known.COMPLETED, SetValues(8, 60.0))
        val entry = workoutExercise("earlier-entry", 0, set).copy(exerciseId = "fly")
        val startedAt = data.clock.instant().minus(Duration.ofHours(hours))
        val workout =
            activeWorkout(entry).copy(id = "earlier", state = WorkoutState.Known.COMPLETED, startedAt = startedAt)
        runBlocking {
            data.database.workoutDao().insert(workout.toLogEntity(startedAt))
            data.database.workoutDao().insertExercises(listOf(entry.toEntity("earlier", startedAt)))
            data.database.workoutDao().insertSets(listOf(set.toEntity("earlier", entry.id, startedAt)))
        }
    }

    private fun recoveryMode(mode: RecoveryMode) = workouts.await { data.preferences.setRecoveryMode(mode) }

    private fun show(reader: WorkoutRecoveryReader = workouts.recovery()) {
        viewModel =
            harness.register(
                "workout",
                WorkoutViewModel(
                    SavedStateHandle(mapOf("workoutId" to workoutId)),
                    workouts.store,
                    ClosedWorkouts(workouts.store),
                    UndoWindow(ApplicationProvider.getApplicationContext<Context>()),
                    data.exerciseRepository,
                    data.programRepository,
                    WorkoutGymReader(data.gymRepository, GymWeights(data.database, data.preferences, Dispatchers.Main)),
                    HistoryReader(data.database, Dispatchers.Main),
                    workouts.records(),
                    reader,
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
        harness.awaitTrue { state.loaded && state.exercises.all { it.name != null } }
    }

    private fun quickWith(exerciseId: String) {
        workoutId = checkNotNull(workouts.await { workouts.starter.startQuick() })
        show()
        viewModel.changes.addExercise(exerciseId, "$exerciseId-option")
        harness.awaitTrue { state.exercises.isNotEmpty() && state.exercises.all { it.name != null } }
    }

    private fun startPlannedPress() {
        data.insert(programRow("strength", "Strength"))
        data.insertPhases(phaseRow("base", "strength", name = "Base"))
        data.insertDays(dayRow("push-day", "strength", "base"))
        data.insertSessions(sessionRow("push", "strength", "push-day", name = "Push"))
        data.insertSessions(sessionRow("next", "strength", "push-day", position = 1, name = "Next"))
        data.insertBlocks(blockRow("press-block", "strength", "push", "press"))
        data.insertBlocks(blockRow("next-block", "strength", "next", "fly"))
        data.insertSets(setRow("press-1", "strength", "press-block"), setRow("next-1", "strength", "next-block"))
        check(workouts.await { data.planWriter.start("strength", LocalDate.now(data.clock)).await() })
        val run =
            runBlocking {
                data.database
                    .programRunDao()
                    .findLiveForProgram("strength")
                    .single()
            }
        val occurrence = OccurrenceKey(run.id, SlotKey("base", 0, "push-day"), "push")
        workoutId = checkNotNull(workouts.await { workouts.starter.startPlanned(occurrence) })
    }

    @Test
    fun chestTrainedYesterdayWarnsOnTheAddedExerciseWhichCanStillBeLogged() {
        trainedChestHoursAgo(20)

        quickWith("press")

        harness.awaitTrue { state.exercises.single().recovery != null }
        val warning = checkNotNull(state.exercises.single().recovery)
        assertThat(warning.muscleName).isEqualTo("Chest")
        assertThat(warning.elapsedHours).isEqualTo(20)
        assertThat(warning.requiredHours).isEqualTo(48)
        val set =
            state.exercises
                .single()
                .sets
                .first()
                .id
        viewModel.values.type(set, SetField.REPS, "8", Locale.US)
        viewModel.values.type(set, SetField.WEIGHT, "60", Locale.US)
        harness.settle()
        viewModel.setDone(set)
        data.awaitWrites()
        harness.awaitTrue {
            workouts
                .stored(workoutId)
                ?.toWorkout()
                ?.set(set)
                ?.status == SetStatus.Known.COMPLETED
        }
    }

    @Test
    fun noWarningWhenTheCheckIsOff() {
        trainedChestHoursAgo(20)
        quickWith("press")
        // The warning shows that the check runs, so that its absence is not just a check that has not answered yet.
        harness.awaitTrue { state.exercises.single().recovery != null }

        recoveryMode(RecoveryMode.OFF)

        harness.awaitTrue { state.exercises.single().recovery == null }
        assertThat(state.exercises.single().recovery).isNull()
    }

    @Test
    fun onlyAddedAndReplacedExercisesOfAPlannedWorkoutAreCheckedAgainstWhatIsPlanned() {
        trainedChestHoursAgo(20)
        startPlannedPress()
        val candidates = mutableListOf<RecoveryCandidate>()
        val planned = mutableListOf<PlannedRecoverySession>()
        val today = LocalDate.now(data.clock)
        val projected =
            object : ProjectedSessionsSource {
                override fun observeUpcoming(
                    from: LocalDate,
                    days: Int,
                ) = flowOf(
                    listOf(
                        ProjectedSession("strength", "Strength", "push", today, null),
                        ProjectedSession("strength", "Strength", "next", today.plusDays(1), 9 * 60),
                    ),
                )
            }

        show(
            workouts.recovery(projected = projected) { candidate, performed, upcoming, inputs, crossProgram ->
                candidates += candidate
                planned += upcoming
                RecoveryExecutionCheck.check(candidate, performed, upcoming, inputs, crossProgram)
            },
        )
        harness.settle()

        assertThat(candidates).isEmpty()
        assertThat(state.exercises.single().recovery).isNull()

        viewModel.changes.addExercise("fly", "fly-option")

        harness.awaitTrue { state.exercises.size == 2 && candidates.isNotEmpty() }
        assertThat(candidates.flatMap { it.exerciseIds }.toSet()).isEqualTo(setOf("fly"))
        // The session being performed is left out.
        assertThat(planned.map { it.sessionId }.toSet()).isEqualTo(setOf("next"))
        harness.awaitTrue { state.exercises.last().name != null }
        viewModel.changes.doNow(state.exercises.last().id)
        harness.awaitTrue { state.exercises.first().recovery != null }
        assertThat(state.exercises.first().recovery).isNotNull()
    }
}
