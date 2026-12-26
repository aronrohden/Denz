package dk.rohden.denz.exercises.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val DEBOUNCE_MILLIS = 300L
private const val TIMEOUT_MILLIS = 10_000L

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class MuscleGroupViewModelTest {
    private val scheduler = TestCoroutineScheduler()
    private val data = MasterDataFixture()
    private val store = ViewModelStore()

    @Before
    fun setMain() {
        Dispatchers.setMain(StandardTestDispatcher(scheduler))
        data.seed()
    }

    @After
    fun close() {
        store.clear()
        scheduler.runCurrent()
        data.close()
        Dispatchers.resetMain()
    }

    // Room answers on its own threads, so the main dispatcher is run until the state is there.
    private fun awaitTrue(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MILLIS
        scheduler.runCurrent()
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "Timed out" }
            Thread.sleep(5)
            scheduler.runCurrent()
        }
    }

    private fun <T : ViewModel> register(
        key: String,
        viewModel: T,
    ): T {
        val factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <V : ViewModel> create(modelClass: Class<V>): V = viewModel as V
            }
        return ViewModelProvider(store, factory)[key, viewModel::class.java]
    }

    private fun editor(
        savedState: SavedStateHandle = SavedStateHandle(),
        key: String = "editor",
    ): MuscleGroupEditorViewModel {
        val viewModel = register(key, MuscleGroupEditorViewModel(data.repository, savedState, data.ids))
        awaitTrue { viewModel.uiState.value.loaded }
        return viewModel
    }

    private fun opened(slug: String) = SavedStateHandle(mapOf("muscleGroupId" to defaultId(slug)))

    private fun settle() {
        scheduler.advanceTimeBy(DEBOUNCE_MILLIS)
        scheduler.runCurrent()
        data.awaitWrites()
    }

    private fun ownGroups() = data.stored().filter { it.defaultKey == null }

    @Test
    fun aNewGroupIsStoredAShortWhileAfterItsNameIsValid() {
        val viewModel = editor()

        viewModel.changeName("Serratus")
        data.awaitWrites()
        assertThat(ownGroups()).isEmpty()

        settle()
        val group = ownGroups().single()
        assertThat(group.id).isEqualTo("group-1")
        assertThat(group.name).isEqualTo("Serratus")
        assertThat(group.recoverySeconds).isEqualTo(172_800.0)
    }

    @Test
    fun typingOnUpdatesTheSameGroup() {
        val viewModel = editor()
        viewModel.changeName("Serr")
        settle()

        viewModel.changeName("Serratus")
        settle()

        assertThat(ownGroups().map { it.name }).containsExactly("Serratus")
    }

    @Test
    fun leavingWithoutANameStoresNothing() {
        editor()

        store.clear()
        data.awaitWrites()

        assertThat(data.stored()).hasSize(20)
    }

    @Test
    fun leavingStoresWhatWasTypedAtOnce() {
        editor().changeName("Serratus")

        store.clear()
        data.awaitWrites()

        assertThat(ownGroups().map { it.name }).containsExactly("Serratus")
    }

    @Test
    fun aRestoredProcessStoresTheDraftOnceWithItsRecoveryPeriod() {
        val savedState = SavedStateHandle()
        val before = editor(savedState)
        before.changeRecovery(24)
        before.changeName("Serratus")
        data.awaitWrites()
        val kept = savedState.keys().associateWith { savedState.get<Any?>(it) }
        assertThat(ownGroups()).isEmpty()

        val restored = editor(SavedStateHandle(kept), key = "restored")
        data.awaitWrites()

        assertThat(restored.uiState.value.name).isEqualTo("Serratus")
        assertThat(restored.uiState.value.recoveryHours).isEqualTo(24)
        val group = ownGroups().single()
        assertThat(group.id).isEqualTo("group-1")
        assertThat(group.recoverySeconds).isEqualTo(86_400.0)

        // The first process is gone; its delayed write must not add a second group.
        settle()
        assertThat(ownGroups()).hasSize(1)
    }

    @Test
    fun aNameThatIsUsedShowsAnErrorAndIsNotStored() {
        val viewModel = editor()

        viewModel.changeName("biceps ")
        settle()

        assertThat(viewModel.uiState.value.nameError).isEqualTo(NameError.DUPLICATE)
        assertThat(ownGroups()).isEmpty()
        assertThat(checkNotNull(data.storedNamed("Biceps")).localRevision).isEqualTo(1L)
    }

    @Test
    fun anEmptyTooLongOrControlCharacterNameShowsAnErrorAndIsNotStored() {
        val viewModel = editor()

        mapOf(
            "   " to NameError.EMPTY,
            "a".repeat(41) to NameError.TOO_LONG,
            "Two\nlines" to NameError.INVALID_CHARACTERS,
        ).forEach { (input, error) ->
            viewModel.changeName(input)
            settle()

            assertThat(viewModel.uiState.value.nameError, name = input).isEqualTo(error)
            assertThat(ownGroups(), name = input).isEmpty()
        }
    }

    @Test
    fun theNameOfAnArchivedGroupIsReportedAsSuch() {
        data.archive("Neck")
        val viewModel = editor()

        viewModel.changeName("Neck")
        settle()

        assertThat(viewModel.uiState.value.nameError).isEqualTo(NameError.DUPLICATE_ARCHIVED)
        assertThat(ownGroups()).isEmpty()
    }

    @Test
    fun anInvalidNameLeavesTheStoredOne() {
        val viewModel = editor(opened("chest"))

        viewModel.changeName("")
        store.clear()
        data.awaitWrites()

        assertThat(checkNotNull(data.row(defaultId("chest"))).name).isEqualTo("Chest")
    }

    @Test
    fun aPickedRecoveryPeriodIsShownAndStoredAtOnce() {
        val viewModel = editor(opened("chest"))
        assertThat(viewModel.uiState.value.recoveryHours).isEqualTo(48)

        viewModel.changeRecovery(72)
        assertThat(viewModel.uiState.value.recoveryHours).isEqualTo(72)
        data.awaitWrites()

        assertThat(checkNotNull(data.row(defaultId("chest"))).recoverySeconds).isEqualTo(259_200.0)
    }

    @Test
    fun aGroupThatNoLongerExistsIsReportedAsMissing() {
        data.delete("Chest")

        assertThat(editor(opened("chest")).uiState.value.missing).isTrue()
    }

    @Test
    fun aNewGroupIsNotMissing() {
        assertThat(editor().uiState.value.missing).isEqualTo(false)
        assertThat(editor(opened("abs"), key = "existing").uiState.value.nameError).isNull()
    }

    @Test
    fun theListHoldsTheGroupsThatAreNotArchivedByName() =
        runBlocking {
            data.archive("Neck")
            data.repository.saveName("own", "adductor longus", 24)
            data.awaitWrites()
            Dispatchers.setMain(Dispatchers.Unconfined)
            val viewModel = register("list", MuscleGroupsViewModel(data.repository, SavedStateHandle()))

            viewModel.uiState.test {
                var state = awaitItem()
                while (state.groups.isEmpty()) state = awaitItem()

                assertThat(state.groups.map { it.name }.take(5))
                    .containsExactly("Abductors", "Abs", "adductor longus", "Adductors", "Biceps")
                assertThat(state.groups).hasSize(20)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun anOverLongSyncedNameIsCutInTheListButNotInTheEditor() {
        val long = "x".repeat(50)
        data.update(checkNotNull(data.row(defaultId("neck"))).copy(name = long))
        val list = register("list", MuscleGroupsViewModel(data.repository, SavedStateHandle()))
        val collector = CoroutineScope(Dispatchers.Unconfined)
        collector.launch { list.uiState.collect() }
        awaitTrue {
            list.uiState.value.groups
                .isNotEmpty()
        }

        assertThat(
            list.uiState.value.groups
                .single { it.id == defaultId("neck") }
                .name,
        ).isEqualTo("x".repeat(40) + "…")
        assertThat(editor(opened("neck")).uiState.value.name).isEqualTo(long)
        assertThat(checkNotNull(data.row(defaultId("neck"))).name).isEqualTo(long)
        collector.cancel()
    }
}
