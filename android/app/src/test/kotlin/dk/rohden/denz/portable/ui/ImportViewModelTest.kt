package dk.rohden.denz.portable.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.portable.PortableError
import dk.rohden.denz.testing.StalledStream
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.cachedImports
import dk.rohden.denz.testing.importCache
import dk.rohden.denz.testing.openedFile
import dk.rohden.denz.testing.portableReader
import dk.rohden.denz.testing.portableResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val URI = "content://files/shared.denz.json"

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ImportViewModelTest {
    private val exercise = portableResource("v1/exercise.denz.json")
    private val accepted = ImportStage.Accepted("Chest Press")

    @After
    fun resetMain() = Dispatchers.resetMain()

    // Everything runs on the test clock, so that the states come in one order.
    private fun TestScope.viewModel(savedState: SavedStateHandle = SavedStateHandle(mapOf("source" to URI))) =
        StandardTestDispatcher(testScheduler).let { dispatcher ->
            Dispatchers.setMain(dispatcher)
            ImportViewModel(portableReader(dispatcher, dispatcher), importCache(dispatcher), savedState)
        }

    private suspend fun expectStages(
        viewModel: ImportViewModel,
        last: ImportStage,
    ) = viewModel.uiState.test {
        assertThat(awaitItem().stage).isEqualTo(ImportStage.Reading())
        assertThat(awaitItem().stage).isEqualTo(last)
        expectNoEvents()
    }

    @Test
    fun aQuickFileIsReadWithoutShowingProgress() =
        runTest {
            openedFile(URI, exercise)

            expectStages(viewModel(), accepted)
        }

    @Test
    fun aRefusedFileSaysWhy() =
        runTest {
            openedFile(URI, portableResource("hostile/not-denz.json"))

            expectStages(viewModel(), ImportStage.Refused(PortableError.NotDenz))
        }

    @Test
    fun aFileOverTheLimitIsNotKept() =
        runTest {
            openedFile(URI, ByteArray(2 * 1_048_576))

            expectStages(viewModel(), ImportStage.Refused(PortableError.TooLarge))
            assertThat(cachedImports()).isEmpty()
        }

    @Test
    fun theReadBytesAreKeptWhileTheScreenIsThereAndThenDeleted() =
        runTest {
            openedFile(URI, exercise)
            val store = ViewModelStore().apply { put("import", viewModel()) }
            advanceUntilIdle()

            assertThat(cachedImports().map { it.readBytes().decodeToString() })
                .containsExactly(exercise.decodeToString())
            store.clear()
            advanceUntilIdle()
            assertThat(cachedImports()).isEmpty()
        }

    @Test
    fun aRestoredScreenShowsTheSameFromItsOwnCopy() =
        runTest {
            openedFile(URI, exercise)
            val savedState = SavedStateHandle(mapOf("source" to URI))
            expectStages(viewModel(savedState), accepted)
            // After the process has died, the permission to read the source may be gone.
            openedFile(URI) { throw SecurityException("no grant") }
            val restored = SavedStateHandle(savedState.keys().associateWith { savedState.get<String>(it) })

            expectStages(viewModel(restored), accepted)
        }

    @Test
    fun progressShowsAfterAMomentAndLeavingStopsTheReading() {
        val harness = ViewModelHarness(awaitWrites = {})
        val stalled = StalledStream()
        openedFile(URI) { stalled }
        val viewModel =
            harness.register(
                "import",
                ImportViewModel(portableReader(), importCache(), SavedStateHandle(mapOf("source" to URI))),
            )

        assertThat(viewModel.uiState.value.stage).isEqualTo(ImportStage.Reading())
        harness.settle()
        assertThat(viewModel.uiState.value.stage).isEqualTo(ImportStage.Reading(showsProgress = true))

        val reading = viewModel.viewModelScope.coroutineContext.job
        harness.store.clear()
        harness.awaitTrue { reading.isCompleted }

        // The provider has still not answered.
        assertThat(cachedImports()).isEmpty()
        stalled.release()
        harness.close()
    }
}
