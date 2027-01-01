package dk.rohden.denz.workout.ui

import android.content.Context
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEmpty
import dk.rohden.denz.data.gym.GymWeights
import dk.rohden.denz.data.workout.ClosedWorkouts
import dk.rohden.denz.data.workout.HistoryReader
import dk.rohden.denz.data.workout.MachineNoteRepository
import dk.rohden.denz.data.workout.toWorkout
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.SetField
import dk.rohden.denz.domain.workout.SetProgress
import dk.rohden.denz.domain.workout.SetStatus
import dk.rohden.denz.sync.data.UndoWindow
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Collections

/** Logging shows at once, without waiting for storage and without touching it on the main thread. */
@RunWith(RobolectricTestRunner::class)
class WorkoutResponsivenessTest {
    private var watching = false
    private val statements = Collections.synchronizedList(mutableListOf<String>())
    private val onMainThread = Collections.synchronizedList(mutableListOf<String>())
    private val data =
        MasterDataFixture(
            onQuery = { sql ->
                if (watching) {
                    statements += sql
                    if (Looper.getMainLooper().isCurrentThread) onMainThread += sql
                }
            },
        )
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)
    private val store = workouts.store
    private lateinit var viewModel: WorkoutViewModel
    private lateinit var workoutId: String

    private val state get() = viewModel.uiState.value

    @Before
    fun startPush() {
        val occurrence = workouts.startStrength()
        data.useWeightUnit(WeightUnit.KG)
        workoutId = checkNotNull(workouts.await { workouts.starter.startPlanned(occurrence) })
        viewModel =
            harness.register(
                "workout",
                WorkoutViewModel(
                    SavedStateHandle(mapOf("workoutId" to workoutId)),
                    store,
                    ClosedWorkouts(store),
                    UndoWindow(ApplicationProvider.getApplicationContext<Context>()),
                    data.exerciseRepository,
                    data.programRepository,
                    WorkoutGymReader(data.gymRepository, GymWeights(data.database, data.preferences, Dispatchers.Main)),
                    HistoryReader(data.database, Dispatchers.Main),
                    workouts.records(),
                    workouts.recovery(),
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
        harness.awaitTrue { state.exercises.isNotEmpty() && state.exercises.first().name != null }
        harness.awaitTrue { workouts.stored(workoutId)?.sets?.size == 3 }
    }

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun sets() = state.exercises.flatMap { it.sets }

    private fun stored() = checkNotNull(workouts.stored(workoutId)).toWorkout()

    private fun logAndRearrange() {
        val first = sets().single { it.status == SetProgress.CURRENT }.id
        val (press, fly) = state.exercises.map { it.id }

        viewModel.setDone(first)
        harness.awaitTrue { sets().first().status == SetProgress.COMPLETED }
        viewModel.values.step(sets()[1].id, SetField.REPS, true)
        harness.awaitTrue { sets()[1].values.reps == 9 }
        viewModel.order.jump(fly)
        harness.awaitTrue { state.currentExerciseId == fly }
        viewModel.changes.doNow(press)
        harness.awaitTrue { state.currentExerciseId == press }
        viewModel.order.reorder(listOf(fly, press))
        harness.awaitTrue { state.exercises.map { it.id } == listOf(fly, press) }
    }

    @Test
    fun setDoneStepsAndMovesShowWhileStorageIsStillBusy() {
        val gate = CompletableDeferred<Unit>()
        data.queue.enqueue { gate.await() }
        val before = stored()

        logAndRearrange()

        assertThat(stored()).isEqualTo(before)
        gate.complete(Unit)
        harness.awaitTrue {
            stored().exercises.map { it.exerciseId } == listOf("fly", "press") &&
                stored().exercises.flatMap { it.sets }.any { it.status == SetStatus.Known.COMPLETED }
        }
    }

    @Test
    fun loggingReadsAndWritesNothingOnTheMainThread() {
        watching = true

        logAndRearrange()
        viewModel.undoSet()
        harness.runCurrent()
        data.awaitWrites()

        watching = false
        assertThat(statements).isNotEmpty()
        assertThat(onMainThread).isEmpty()
        // The watch does see a statement made here.
        watching = true
        data.database.query("SELECT 1", null).close()
        assertThat(onMainThread).isNotEmpty()
    }
}
