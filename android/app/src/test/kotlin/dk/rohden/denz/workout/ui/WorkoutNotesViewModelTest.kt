package dk.rohden.denz.workout.ui

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.data.gym.GymWeights
import dk.rohden.denz.data.workout.ClosedWorkouts
import dk.rohden.denz.data.workout.HistoryReader
import dk.rohden.denz.data.workout.MachineNoteRepository
import dk.rohden.denz.data.workout.NoBodyweight
import dk.rohden.denz.data.workout.toWorkout
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.workout.AddExercise
import dk.rohden.denz.domain.workout.WorkoutExercise
import dk.rohden.denz.domain.workout.WorkoutSet
import dk.rohden.denz.logdetail.ui.LogDetailViewModel
import dk.rohden.denz.sync.data.UndoWindow
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.WorkoutFixture
import dk.rohden.denz.testing.gymRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Notes of workouts, exercises and sets, and the machine settings per gym, over real storage. */
@RunWith(RobolectricTestRunner::class)
class WorkoutNotesViewModelTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private val workouts = WorkoutFixture(data, harness)
    private val store = workouts.store
    private val machineNotes = MachineNoteRepository(data.database, data.queue, data.clock)
    private lateinit var viewModel: WorkoutViewModel
    private lateinit var workoutId: String
    private var shown = 0

    private val state get() = viewModel.uiState.value

    private val exercise get() = state.exercises.first()

    @After
    fun close() {
        harness.close()
        data.close()
    }

    /** "Push" from the plan, whose press has the plan note "Slow". */
    private fun startPush() {
        val occurrence = workouts.startStrength()
        workoutId = checkNotNull(workouts.await { workouts.starter.startPlanned(occurrence) })
        show()
    }

    private fun show() {
        viewModel =
            harness.register(
                "workout${shown++}",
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
                    machineNotes,
                    workouts.device,
                    workouts.rest,
                    workouts.notificationPermission,
                    workouts.interactions,
                    data.ids,
                    Dispatchers.Main,
                ),
            )
        data.scope.launch { viewModel.uiState.collect {} }
        harness.awaitTrue { state.exercises.firstOrNull()?.let { it.name != null && it.machineNote != null } == true }
    }

    private fun addPress() =
        AddExercise(
            WorkoutExercise(
                id = "added",
                position = 0,
                exerciseId = "press",
                optionId = "press-option",
                plannedOptionId = null,
                blockId = null,
                trackingType = TrackingType.Known.REPS_WEIGHT,
                convention = WeightConvention.Known.TOTAL_INCL_BAR,
                sets = listOf(WorkoutSet("added-0", 0, SetKind.Known.WORKING)),
            ),
        )

    private fun stored() = checkNotNull(workouts.stored(workoutId)).toWorkout()

    private fun awaitStored(condition: () -> Boolean) = harness.awaitTrue(condition)

    private fun note(
        kind: NoteKind,
        id: String = "",
    ) = EditedNote(kind, id)

    @Test
    fun notesOfTheWorkoutAnExerciseAndASetAreStoredAsTyped() {
        startPush()
        val set = exercise.sets.first().id
        viewModel.setDone(set)

        viewModel.notes.write(note(NoteKind.WORKOUT), "  Slept badly\nshort session ")
        viewModel.notes.write(note(NoteKind.EXERCISE, exercise.id), "elbows in")
        viewModel.notes.write(note(NoteKind.SET, set), "knee felt off <b>www.denz.dk</b>")

        awaitStored { stored().exercises[0].sets[0].note != null }
        assertThat(stored().note).isEqualTo("  Slept badly\nshort session ")
        assertThat(stored().exercises[0].note).isEqualTo("elbows in")
        assertThat(stored().exercises[0].sets[0].note).isEqualTo("knee felt off <b>www.denz.dk</b>")
        harness.awaitTrue { exercise.sets[0].note == "knee felt off <b>www.denz.dk</b>" }
        assertThat(state.note).isEqualTo("  Slept badly\nshort session ")
        assertThat(exercise.note).isEqualTo("elbows in")

        viewModel.notes.write(note(NoteKind.EXERCISE, exercise.id), "")

        awaitStored { stored().exercises[0].note == null }
    }

    @Test
    fun aNoteThatIsTooLongOrHasControlCharactersKeepsTheStoredText() {
        startPush()
        val valid = "n".repeat(1_000)

        viewModel.notes.write(note(NoteKind.WORKOUT), valid)
        viewModel.notes.write(note(NoteKind.WORKOUT), valid + "n")
        viewModel.notes.write(note(NoteKind.WORKOUT), "bell\u0007")
        viewModel.notes.write(note(NoteKind.MACHINE, exercise.id), "m".repeat(200))
        viewModel.notes.write(note(NoteKind.MACHINE, exercise.id), "m".repeat(201))
        viewModel.notes.write(note(NoteKind.MACHINE, exercise.id), "tab\there")

        data.awaitWrites()
        assertThat(stored().note).isEqualTo(valid)
        harness.awaitTrue { exercise.machineNote == "m".repeat(200) }
    }

    @Test
    fun thePlanNoteIsShownOnItsExercise() {
        startPush()

        assertThat(exercise.planNote).isEqualTo("Slow")
        assertThat(state.exercises[1].planNote).isNull()
    }

    @Test
    fun typedNotesAreThereAfterTheProcessIsGone() {
        startPush()
        viewModel.notes.write(note(NoteKind.EXERCISE, exercise.id), "seat high")
        data.awaitWrites()

        val restored = workouts.newStore()
        workouts.await { restored.ensureLoaded() }

        assertThat(
            restored.workout.value
                ?.exercises
                ?.first()
                ?.note,
        ).isEqualTo("seat high")
    }

    @Test
    fun theMachineNoteComesBackInTheNextWorkoutAndOnlyAtItsGym() {
        startPush()
        data.insert(gymRow("home", "Home", createdAt = MasterDataFixture.NOW.plusSeconds(1)))
        viewModel.notes.write(note(NoteKind.MACHINE, exercise.id), "seat 4")
        harness.awaitTrue { exercise.machineNote == "seat 4" }
        viewModel.finish()
        harness.awaitTrue { store.workout.value == null }

        workoutId = checkNotNull(workouts.await { workouts.starter.startQuick() })
        store.apply(addPress())
        show()

        harness.awaitTrue { exercise.machineNote == "seat 4" }

        viewModel.setGym("home")

        harness.awaitTrue { state.gym.name == "Home" && exercise.machineNote == "" }
        viewModel.notes.write(note(NoteKind.MACHINE, exercise.id), "seat 2")
        harness.awaitTrue { exercise.machineNote == "seat 2" }
        assertThat(workouts.first(machineNotes.observe("home", setOf("press")))).isEqualTo(mapOf("press" to "seat 2"))
    }

    @Test
    fun theLogDetailShowsTheNotes() {
        startPush()
        val set = exercise.sets.first().id
        viewModel.notes.write(note(NoteKind.WORKOUT), "good day")
        viewModel.notes.write(note(NoteKind.EXERCISE, exercise.id), "elbows in")
        viewModel.notes.write(note(NoteKind.SET, set), "knee felt off")
        viewModel.finish()
        harness.awaitTrue { store.workout.value == null }

        val log =
            harness.register(
                "log",
                LogDetailViewModel(
                    SavedStateHandle(mapOf("workoutId" to workoutId)),
                    store,
                    workouts.repository,
                    data.exerciseRepository,
                    data.programRepository,
                    workouts.installId,
                    workouts.starter,
                    NoBodyweight(),
                    ClosedWorkouts(store),
                    data.planWriter,
                    data.ids,
                    Dispatchers.Main,
                ),
            )
        data.scope.launch { log.uiState.collect {} }

        harness.awaitTrue {
            log.uiState.value.exercises
                .firstOrNull()
                ?.name != null
        }
        val logged = log.uiState.value
        assertThat(logged.note).isEqualTo("good day")
        assertThat(logged.exercises[0].planNote).isEqualTo("Slow")
        assertThat(logged.exercises[0].note).isEqualTo("elbows in")
        assertThat(logged.exercises[0].sets[0].note).isEqualTo("knee felt off")
    }
}
