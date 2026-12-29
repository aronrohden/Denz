package dk.rohden.denz.programs.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.data.masterdata.ExerciseLibrary
import dk.rohden.denz.data.masterdata.ExerciseLibrarySource
import dk.rohden.denz.data.program.PlanShare
import dk.rohden.denz.data.program.PlanWriter
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.data.sync.isDirty
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.testing.AccountFixture
import dk.rohden.denz.testing.ViewModelHarness
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger

/** Programs on a device that is offline and signed out, over storage that outlives the process. */
@RunWith(RobolectricTestRunner::class)
class ProgramsOfflineTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val clock = Clock.fixed(Instant.parse("2026-12-20T08:00:00Z"), ZoneOffset.UTC)
    private lateinit var account: AccountFixture
    private val harness = ViewModelHarness { runBlocking(Dispatchers.IO) { account.drain() } }
    private val ids = AtomicInteger()

    @Before
    fun open() {
        account = AccountFixture(folder.root, clock)
        account.online = false
    }

    @After
    fun close() {
        harness.close()
        account.close()
    }

    @Test
    fun aProgramCreatedOfflineIsADraftThatIsKeptAndWaitsForUpload() {
        val viewModel =
            harness.register(
                "programs",
                ProgramsViewModel(
                    ProgramRepository(account.database, NoExercises, Dispatchers.Default),
                    PlanWriter(account.database, account.queue, clock, IdGenerator { "p-${ids.incrementAndGet()}" }),
                    SavedStateHandle(),
                    Dispatchers.Default,
                    PlanShare { _, _ -> null },
                    clock,
                ),
            )
        viewModel.uiState.onEach { }.launchIn(viewModel.viewModelScope)

        viewModel.startNewProgram()
        viewModel.chooseBlank()
        viewModel.changeName("My split")
        viewModel.createProgram()
        harness.awaitTrue { viewModel.uiState.value.openProgramId != null }
        harness.store.clear()
        account.restart()

        assertThat(account.repository.state.value).isEqualTo(AccountState.SignedOut)
        val id = "p-1"
        val stored = runBlocking(Dispatchers.IO) { account.database.programDao().findByIdIncludingDeleted(id) }
        assertThat(checkNotNull(stored).name).isEqualTo("My split")
        assertThat(stored.lifecycle).isEqualTo("draft")
        assertThat(stored.isDirty()).isTrue()
        assertThat(account.meApiRequests.get()).isEqualTo(0)
    }
}

private object NoExercises : ExerciseLibrarySource {
    override fun observe() = flowOf(ExerciseLibrary())
}
