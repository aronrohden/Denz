package dk.rohden.denz.exercises.ui

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.variationId
import dk.rohden.denz.testing.ViewModelHarness
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class VariationViewModelTest {
    private val data = MasterDataFixture().apply { seed() }
    private val harness = ViewModelHarness(data)

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun editor(
        savedState: SavedStateHandle = SavedStateHandle(),
        key: String = "editor",
    ): VariationEditorViewModel {
        val viewModel =
            harness.register(key, VariationEditorViewModel(data.variationRepository, savedState, data.ids))
        harness.awaitTrue { viewModel.uiState.value.loaded }
        return viewModel
    }

    private fun own() = data.storedVariations().filter { it.defaultKey == null }

    @Test
    fun aNewVariationIsStoredAShortWhileAfterItsNameIsValid() {
        val viewModel = editor()

        viewModel.changeName("Deficit")
        data.awaitWrites()
        assertThat(own()).isEmpty()
        harness.settle()

        val variation = own().single()
        assertThat(variation.name).isEqualTo("Deficit")
        assertThat(variation.syncedRevision).isEqualTo(0L)
    }

    @Test
    fun leavingStoresWhatWasTypedAndLeavingWithoutANameStoresNothing() {
        editor()
        editor(key = "typed").changeName("Deficit")

        harness.store.clear()
        data.awaitWrites()

        assertThat(own().map { it.name }).containsExactly("Deficit")
    }

    @Test
    fun aRestoredProcessStoresTheDraftOnce() {
        val savedState = SavedStateHandle()
        editor(savedState).changeName("Deficit")
        val kept = savedState.keys().associateWith { savedState.get<Any?>(it) }

        editor(SavedStateHandle(kept), key = "restored")
        data.awaitWrites()
        harness.settle()

        assertThat(own().map { it.name }).containsExactly("Deficit")
    }

    @Test
    fun anInvalidNameShowsItsErrorAndIsNotStored() {
        data.update(checkNotNull(data.variationNamed("Paused")).copy(archived = true))
        val viewModel = editor()

        mapOf(
            "incline " to NameError.DUPLICATE,
            "Paused" to NameError.DUPLICATE_ARCHIVED,
            "   " to NameError.EMPTY,
            "a".repeat(41) to NameError.TOO_LONG,
            "Two\nlines" to NameError.INVALID_CHARACTERS,
        ).forEach { (input, error) ->
            viewModel.changeName(input)
            harness.settle()

            assertThat(viewModel.uiState.value.nameError, name = input).isEqualTo(error)
            assertThat(own(), name = input).isEmpty()
        }
    }

    @Test
    fun renamingADefaultKeepsItsKey() {
        val viewModel = editor(SavedStateHandle(mapOf("variationId" to variationId("eccentric"))))

        viewModel.changeName("Negative")
        harness.settle()

        val variation = checkNotNull(data.variationRow(variationId("eccentric")))
        assertThat(variation.name).isEqualTo("Negative")
        assertThat(variation.defaultKey).isEqualTo("variation.eccentric")
    }

    @Test
    fun theListHoldsTheVariationsThatAreNotArchivedByName() =
        runBlocking {
            data.update(checkNotNull(data.variationNamed("Decline")).copy(archived = true))
            Dispatchers.setMain(Dispatchers.Unconfined)
            val viewModel = harness.register("list", VariationsViewModel(data.variationRepository, SavedStateHandle()))

            viewModel.uiState.test {
                var state = awaitItem()
                while (state.variations.isEmpty()) state = awaitItem()

                assertThat(state.variations.map { it.name }).containsExactly(
                    "Close-Grip",
                    "Eccentric",
                    "Incline",
                    "Neutral-Grip",
                    "Paused",
                    "Reverse-Grip",
                    "Seated",
                    "Single-Arm",
                    "Single-Leg",
                    "Standing",
                    "Wide-Grip",
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun anOverLongSyncedNameIsCutInTheListButNotInTheEditor() {
        val long = "x".repeat(50)
        data.update(checkNotNull(data.variationRow(variationId("incline"))).copy(name = long))
        val list = harness.register("list", VariationsViewModel(data.variationRepository, SavedStateHandle()))
        val collector = CoroutineScope(Dispatchers.Unconfined)
        collector.launch { list.uiState.collect() }
        harness.awaitTrue {
            list.uiState.value.variations
                .isNotEmpty()
        }

        assertThat(
            list.uiState.value.variations
                .single { it.id == variationId("incline") }
                .name,
        ).isEqualTo("x".repeat(40) + "…")
        val editing = editor(SavedStateHandle(mapOf("variationId" to variationId("incline"))))
        assertThat(editing.uiState.value.name).isEqualTo(long)
        assertThat(checkNotNull(data.variationRow(variationId("incline"))).name).isEqualTo(long)
        collector.cancel()
    }
}
