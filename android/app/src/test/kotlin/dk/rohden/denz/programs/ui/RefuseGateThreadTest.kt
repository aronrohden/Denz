package dk.rohden.denz.programs.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import dk.rohden.denz.data.program.LifecycleChange
import dk.rohden.denz.data.program.PlanEditing
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.session
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.testWording
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList

/** The editor with the application scope of the app, which runs on background threads. */
@RunWith(RobolectricTestRunner::class)
class RefuseGateThreadTest {
    private val data = MasterDataFixture()
    private val harness = ViewModelHarness(data)
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val editing = ThreadRecordingEditing(data.planWriter)

    @Before
    fun program() {
        data.seed()
        data.addChestExercise("press", "Chest Press")
        data.insert(programRow("p", "Strength"))
        data.insertPhases(phaseRow("phase", "p"))
        data.insertDays(dayRow("day-1", "p", "phase"), dayRow("day-2", "p", "phase", 1))
        data.insertSessions(
            sessionRow("upper", "p", "day-1", name = "Upper"),
            sessionRow("push", "p", "day-2", name = "Push"),
        )
        data.insertBlocks(
            blockRow("upper-block", "p", "upper", "press"),
            blockRow("push-block", "p", "push", "press"),
        )
        runBlocking { data.preferences.setRecoveryMode(RecoveryMode.REFUSE) }
        data.awaitWrites()
    }

    @After
    fun close() {
        harness.close()
        applicationScope.cancel()
        data.close()
    }

    @Test
    fun whatFollowsTheGateRunsOnTheMainThreadAndKeepsWhatWasTypedMeanwhile() {
        val viewModel = viewModel()

        viewModel.callbacks.sessions.onTimeChange("push", 7 * 60)
        viewModel.callbacks.onStart()
        viewModel.changeName("Renamed")
        harness.awaitTrue { editing.calls.size == 3 }

        assertThat(editing.calls.map { it.first }).containsExactly(
            PlanEdit.SetProgramName("Renamed"),
            PlanEdit.SetSessionTime("push", 7 * 60),
            LifecycleChange.START,
        )
        // The main dispatcher of the harness runs on the thread of the test.
        assertThat(editing.calls.map { it.second }.distinct()).containsExactly(Thread.currentThread())
        data.awaitWrites()
        assertThat(data.storedPlan().name).isEqualTo("Renamed")
        assertThat(data.storedPlan().session("push")?.timeOfDayMinutes).isEqualTo(7 * 60)
    }

    @Test
    fun anEditThatIsStillBeingCheckedIsStoredAfterTheEditorIsClosed() {
        val viewModel = viewModel()

        viewModel.callbacks.sessions.onTimeChange("push", 7 * 60)
        assertThat(editing.calls.size).isEqualTo(0)
        harness.store.clear()

        harness.awaitTrue { data.storedPlan().session("push")?.timeOfDayMinutes == 7 * 60 }
        assertThat(editing.calls.single().second).isEqualTo(Thread.currentThread())
    }

    private fun viewModel(): ProgramEditorViewModel {
        val viewModel =
            harness.register(
                "program",
                ProgramEditorViewModel(
                    data.programRepository,
                    editing,
                    data.recoveryInputsReader,
                    SavedStateHandle(mapOf("programId" to "p")),
                    Dispatchers.Default,
                    data.ids,
                    data.gymSupport,
                    data.planSharing,
                    testWording(),
                    data.localUserEdits,
                    clock = Clock.systemUTC(),
                    applicationScope = applicationScope,
                ),
            )
        viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)
        harness.awaitTrue { viewModel.uiState.value.loaded }
        return viewModel
    }

    private class ThreadRecordingEditing(
        private val delegate: PlanEditing,
    ) : PlanEditing by delegate {
        val calls = CopyOnWriteArrayList<Pair<Any, Thread>>()

        override fun write(
            programId: String,
            edit: PlanEdit,
        ): Deferred<Boolean> {
            calls += edit to Thread.currentThread()
            return delegate.write(programId, edit)
        }

        override fun change(
            programId: String,
            change: LifecycleChange,
            startDay: LocalDate?,
        ): Deferred<Boolean> {
            calls += change to Thread.currentThread()
            return delegate.change(programId, change, startDay)
        }
    }
}
