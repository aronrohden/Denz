package dk.rohden.denz.gyms.ui

import androidx.lifecycle.viewModelScope
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.data.gym.DeletedGym
import dk.rohden.denz.data.gym.GymEditing
import dk.rohden.denz.data.gym.GymOverview
import dk.rohden.denz.data.gym.GymOverviewSource
import dk.rohden.denz.portable.data.GymShare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class GymsViewModelTest {
    private val gyms = MutableStateFlow(emptyList<GymOverview>())
    private val locale = Locale.getDefault()

    @Before
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        // The rows are mapped on another thread, which must be done before the main dispatcher is reset.
        val jobs = viewModels.map { it.viewModelScope.coroutineContext.job }
        jobs.forEach { it.cancel() }
        runBlocking { jobs.joinAll() }
        Dispatchers.resetMain()
        Locale.setDefault(locale)
    }

    private val editing = FakeGymEditing()

    private val viewModels = mutableListOf<GymsViewModel>()

    private fun viewModel(sharing: GymShare = GymShare { null }) =
        GymsViewModel({ gyms }, editing, sharing).also { viewModels += it }

    private fun gym(
        name: String,
        isDefault: Boolean = false,
        everythingAvailable: Boolean = true,
        availableTypes: Int = 0,
    ) = GymOverview(name, name, isDefault, everythingAvailable, availableTypes)

    private suspend fun ReceiveTurbine<GymsUiState>.awaitLoaded(): GymsUiState {
        var state = awaitItem()
        while (!state.loaded) state = awaitItem()
        return state
    }

    @Test
    fun aFinishedFileIsHandedOverOnceAndAFailureIsSaid() =
        runTest {
            val model = viewModel(sharing = { id -> "content://share/$id".takeIf { id == "home" } })

            model.uiState.test {
                awaitLoaded()
                model.export("home")
                assertThat(awaitItem().sharedFile).isEqualTo("content://share/home")
                model.onShared()
                assertThat(awaitItem().sharedFile).isNull()
                model.export("gone")
                val message = checkNotNull(awaitItem().message)
                assertThat(message.message).isEqualTo(R.string.gym_export_failed)
                model.dismissMessage(message.id)
                assertThat(awaitItem().message).isNull()
            }
        }

    @Test
    fun theDefaultGymIsFirstAndTheOthersFollowInTheLanguagesOrder() =
        runTest {
            gyms.value = listOf(gym("zeta"), gym("Éclair"), gym("apple"), gym("Home", isDefault = true))

            viewModel().uiState.test {
                assertThat(awaitLoaded().rows.map { it.name }).containsExactly("Home", "apple", "Éclair", "zeta")
            }
        }

    @Test
    fun onlyAGymWithoutEverythingAvailableSaysHowManyTypesItHas() =
        runTest {
            gyms.value =
                listOf(
                    gym("Home", isDefault = true, everythingAvailable = false, availableTypes = 8),
                    gym("Central", availableTypes = 3),
                )

            viewModel().uiState.test {
                assertThat(awaitLoaded().rows.map { it.equipmentTypes }).containsExactly(8, null)
            }
        }

    @Test
    fun noGymsIsALoadedEmptyListAndAGymThatArrivesIsShown() =
        runTest {
            val viewModel = viewModel()
            assertThat(viewModel.uiState.value.loaded).isFalse()

            viewModel.uiState.test {
                assertThat(awaitLoaded().rows).isEmpty()

                gyms.value = listOf(gym("My gym", isDefault = true))

                assertThat(awaitItem().rows.map { it.name }).containsExactly("My gym")
            }
        }

    @Test
    fun aNewDefaultMovesToTheTopAtOnce() =
        runTest {
            gyms.value = listOf(gym("My gym", isDefault = true), gym("Home"))
            val viewModel = viewModel()

            viewModel.uiState.test {
                awaitLoaded()

                viewModel.setDefault("Home")
                gyms.value = listOf(gym("My gym"), gym("Home", isDefault = true))

                assertThat(awaitItem().rows.map { it.name }).containsExactly("Home", "My gym")
                assertThat(editing.defaults).containsExactly("Home")
            }
        }

    @Test
    fun deletingOffersAnUndoThatRestoresTheGym() =
        runTest {
            editing.deletable = DeletedGym("c", "Central", listOf("e"), listOf("p"))
            val viewModel = viewModel()

            viewModel.uiState.test {
                awaitLoaded()

                viewModel.delete("c")
                val prompt = checkNotNull(awaitItem().undo)
                assertThat(prompt.subject).isEqualTo("Central")
                viewModel.undoDelete(prompt.id)

                assertThat(awaitItem().undo).isNull()
                assertThat(editing.restored).containsExactly(editing.deletable)
            }
        }

    @Test
    fun anUndoRefusedForATakenNameSaysThatTheNameIsUsed() =
        runTest {
            editing.deletable = DeletedGym("c", "Central", emptyList(), emptyList())
            editing.nameTaken = true
            val viewModel = viewModel()

            viewModel.uiState.test {
                awaitLoaded()
                viewModel.delete("c")
                val prompt = checkNotNull(awaitItem().undo)

                viewModel.undoDelete(prompt.id)

                assertThat(awaitItem().undo).isNull()
                val message = checkNotNull(awaitItem().message)
                assertThat(message.message).isEqualTo(R.string.item_error_duplicate)
                viewModel.dismissMessage(message.id)
                assertThat(awaitItem().message).isNull()
            }
        }

    @Test
    fun aDismissedUndoRestoresNothing() =
        runTest {
            editing.deletable = DeletedGym("c", "Central", emptyList(), emptyList())
            val viewModel = viewModel()

            viewModel.uiState.test {
                awaitLoaded()
                viewModel.delete("c")
                val prompt = checkNotNull(awaitItem().undo)

                viewModel.dismissUndo(prompt.id)

                assertThat(awaitItem().undo).isNull()
                viewModel.undoDelete(prompt.id)
                assertThat(editing.restored).isEmpty()
            }
        }

    @Test
    fun aRefusedDeleteOffersNoUndo() =
        runTest {
            val viewModel = viewModel()

            viewModel.uiState.test {
                assertThat(awaitLoaded().undo).isNull()

                viewModel.delete("c")

                expectNoEvents()
            }
        }
}

private class FakeGymEditing : GymEditing {
    val defaults = mutableListOf<String>()
    val restored = mutableListOf<DeletedGym?>()
    var deletable: DeletedGym? = null
    var nameTaken = false

    override fun saveName(
        id: String,
        name: String,
    ) = Unit

    override fun setDefault(id: String) {
        defaults += id
    }

    override suspend fun delete(id: String) = deletable

    override suspend fun restore(deleted: DeletedGym): Boolean {
        restored += deleted
        return !nameTaken
    }
}
