package dk.rohden.denz.gyms.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ViewModelHarness
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GymEditorViewModelTest {
    private val data = MasterDataFixture().apply { seed() }
    private val harness = ViewModelHarness(data)
    private val viewModels = mutableListOf<GymEditorViewModel>()

    @After
    fun close() {
        // The collectors end on Room's threads, and must have ended before the main dispatcher is reset.
        val jobs = viewModels.map { it.viewModelScope.coroutineContext.job }
        harness.store.clear()
        harness.awaitTrue { jobs.all { it.isCompleted } }
        harness.close()
        data.close()
    }

    private fun editor(
        savedState: SavedStateHandle = SavedStateHandle(),
        key: String = "editor",
    ): GymEditorViewModel {
        val viewModel =
            harness.register(
                key,
                GymEditorViewModel(
                    data.gymRepository,
                    data.gymRepository,
                    data.gymInventoryRepository,
                    data.gymInventoryRepository,
                    data.preferences,
                    Dispatchers.Unconfined,
                    savedState,
                    data.ids,
                ),
            )
        viewModels += viewModel
        harness.awaitTrue { viewModel.uiState.value.loaded }
        return viewModel
    }

    private fun names() = data.storedGyms().map { it.name }.sorted()

    @Test
    fun aNewGymIsStoredAShortWhileAfterItsNameIsValid() {
        val viewModel = editor()

        viewModel.changeName("Home")
        data.awaitWrites()
        assertThat(names()).containsExactly("My gym")
        harness.settle()

        assertThat(names()).containsExactly("Home", "My gym")
        assertThat(checkNotNull(data.gymRow(viewModel.gymId)).everythingAvailable).isTrue()
        harness.awaitTrue { viewModel.uiState.value.stored }
        assertThat(viewModel.uiState.value.isDefault).isFalse()
    }

    @Test
    fun leavingWithoutANameStoresNothing() {
        editor().changeName("   ")

        harness.store.clear()
        data.awaitWrites()

        assertThat(names()).containsExactly("My gym")
    }

    @Test
    fun leavingStoresWhatWasTypedAtOnce() {
        editor().changeName("Home")

        harness.store.clear()
        data.awaitWrites()

        assertThat(names()).containsExactly("Home", "My gym")
    }

    @Test
    fun aRestoredProcessStoresTheDraftOnce() {
        val savedState = SavedStateHandle()
        editor(savedState).changeName("Home")
        val kept = savedState.keys().associateWith { savedState.get<Any?>(it) }

        val restored = editor(SavedStateHandle(kept), key = "restored")
        data.awaitWrites()

        assertThat(restored.uiState.value.name).isEqualTo("Home")
        assertThat(names()).containsExactly("Home", "My gym")
        harness.settle()
        assertThat(names()).containsExactly("Home", "My gym")
    }

    @Test
    fun aNameOfAnotherGymShowsAnErrorAndIsNotStored() {
        val viewModel = editor()

        viewModel.changeName("MY GYM")
        harness.settle()

        assertThat(viewModel.uiState.value.nameError).isEqualTo(NameError.DUPLICATE)
        assertThat(names()).containsExactly("My gym")
    }

    @Test
    fun aGymsOwnNameIsNoDuplicate() {
        val id = data.storedGyms().single().id
        val viewModel = editor(SavedStateHandle(mapOf("gymId" to id)))

        viewModel.changeName("MY GYM")
        harness.settle()

        assertThat(viewModel.uiState.value.nameError).isNull()
        assertThat(names()).containsExactly("MY GYM")
    }

    @Test
    fun settingAsDefaultStoresAWaitingNameFirst() {
        val viewModel = editor()
        viewModel.changeName("Home")

        viewModel.setDefault()
        data.awaitWrites()
        harness.awaitTrue { viewModel.uiState.value.isDefault }

        assertThat(data.preferencesRow()?.defaultGymId).isEqualTo(viewModel.gymId)
    }

    @Test
    fun aGymThatDoesNotExistIsMissing() {
        val viewModel = editor(SavedStateHandle(mapOf("gymId" to "gone")))

        assertThat(viewModel.uiState.value.missing).isTrue()
    }
}
