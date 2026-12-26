package dk.rohden.denz.exercises.ui

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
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
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class EquipmentViewModelTest {
    private val data =
        MasterDataFixture().apply {
            seed()
            useWeightUnit(WeightUnit.KG)
        }
    private val harness = ViewModelHarness(data)

    @After
    fun close() {
        harness.close()
        data.close()
    }

    private fun editor(
        savedState: SavedStateHandle = SavedStateHandle(),
        key: String = "editor",
    ): EquipmentEditorViewModel {
        val viewModel =
            harness.register(
                key,
                EquipmentEditorViewModel(data.equipmentRepository, data.preferences, savedState, data.ids),
            )
        harness.awaitTrue { viewModel.uiState.value.loaded }
        return viewModel
    }

    private fun opened(slug: String) = SavedStateHandle(mapOf("equipmentId" to equipmentId(slug)))

    private fun own() = data.storedEquipment().filter { it.defaultKey == null }

    private fun stored(slug: String) = checkNotNull(data.equipmentRow(equipmentId(slug)))

    @Test
    fun aNewTypeStartsWithTotalInclBarNoIncrementAndShownInNames() {
        val state = editor().uiState.value

        assertThat(state.convention).isEqualTo(WeightConvention.Known.TOTAL_INCL_BAR)
        assertThat(state.incrementKg).isNull()
        assertThat(state.showInName).isEqualTo(true)
    }

    @Test
    fun aNewTypeIsStoredAShortWhileAfterItsNameIsValidWithWhatWasChosen() {
        val viewModel = editor()
        viewModel.changeConvention(WeightConvention.Known.STACK)
        viewModel.changeShowInName(false)
        viewModel.changeIncrement("2.5", Locale.US)
        harness.settle()
        assertThat(own()).isEmpty()

        viewModel.changeName("Safety squat bar")
        harness.settle()

        val type = own().single()
        assertThat(type.name).isEqualTo("Safety squat bar")
        assertThat(type.defaultConvention).isEqualTo("stack")
        assertThat(type.defaultIncrementKg).isEqualTo(2.5)
        assertThat(type.showInName).isEqualTo(false)
    }

    @Test
    fun leavingWithoutANameStoresNothing() {
        editor().changeIncrement("2.5", Locale.US)

        harness.store.clear()
        data.awaitWrites()

        assertThat(data.storedEquipment().size).isEqualTo(13)
    }

    @Test
    fun leavingStoresWhatWasTypedAtOnce() {
        val viewModel = editor()
        viewModel.changeName("Sled")
        viewModel.changeIncrement("5", Locale.US)

        harness.store.clear()
        data.awaitWrites()

        assertThat(own().single().defaultIncrementKg).isEqualTo(5.0)
    }

    @Test
    fun aRestoredProcessStoresTheDraftOnce() {
        val savedState = SavedStateHandle()
        val before = editor(savedState)
        before.changeConvention(WeightConvention.Known.SINGLE)
        before.changeName("Sled")
        before.changeIncrement("5", Locale.US)
        val kept = savedState.keys().associateWith { savedState.get<Any?>(it) }

        val restored = editor(SavedStateHandle(kept), key = "restored")
        data.awaitWrites()

        assertThat(restored.uiState.value.name).isEqualTo("Sled")
        assertThat(restored.uiState.value.incrementText).isEqualTo("5")
        val type = own().single()
        assertThat(type.defaultConvention).isEqualTo("single")
        assertThat(type.defaultIncrementKg).isEqualTo(5.0)
        harness.settle()
        assertThat(own().size).isEqualTo(1)
    }

    @Test
    fun aDanishIncrementIsStoredInKilogramsAfterTheDebounce() {
        val viewModel = editor(opened("barbell"))

        viewModel.changeIncrement("1,25", Locale.forLanguageTag("da-DK"))
        data.awaitWrites()
        assertThat(stored("barbell").defaultIncrementKg).isEqualTo(2.5)
        harness.settle()

        assertThat(stored("barbell").defaultIncrementKg).isEqualTo(1.25)
        assertThat(viewModel.uiState.value.incrementKg).isEqualTo(1.25)
    }

    @Test
    fun anInvalidIncrementStoresNothingAlsoWhenItsStartWasValid() {
        val viewModel = editor(opened("barbell"))

        listOf("0", "-2", "60", "abc").forEach {
            viewModel.changeIncrement(it, Locale.US)
            harness.settle()
            assertThat(stored("barbell").defaultIncrementKg, name = it).isEqualTo(2.5)
        }
        viewModel.changeIncrement("6", Locale.US)
        viewModel.changeIncrement("60", Locale.US)
        harness.store.clear()
        data.awaitWrites()

        assertThat(stored("barbell").defaultIncrementKg).isEqualTo(2.5)
        assertThat(stored("barbell").localRevision).isEqualTo(1L)
    }

    @Test
    fun anEmptyIncrementRemovesIt() {
        val viewModel = editor(opened("cable"))

        viewModel.changeIncrement("", Locale.US)
        harness.settle()

        assertThat(stored("cable").defaultIncrementKg).isNull()
        assertThat(viewModel.uiState.value.incrementKg).isNull()
    }

    @Test
    fun switchingTheUnitDropsTheTypedTextAndLeavesTheStoredStep() {
        val viewModel = editor(opened("barbell"))
        data.useWeightUnit(WeightUnit.LB)

        harness.awaitTrue { viewModel.uiState.value.weightUnit == WeightUnit.LB }
        harness.settle()

        assertThat(viewModel.uiState.value.incrementKg).isEqualTo(2.5)
        assertThat(viewModel.uiState.value.incrementText).isNull()
        assertThat(stored("barbell").defaultIncrementKg).isEqualTo(2.5)
        assertThat(stored("barbell").localRevision).isEqualTo(1L)
    }

    @Test
    fun theEditorsOfTheDefaultsSayWhichAreShownInNames() {
        val off =
            data
                .storedEquipment()
                .filterNot { type ->
                    editor(SavedStateHandle(mapOf("equipmentId" to type.id)), key = type.id).uiState.value.showInName
                }.map { it.name }

        assertThat(data.storedEquipment().size).isEqualTo(13)
        assertThat(off.sorted()).containsExactly("Bodyweight", "Rowing Machine")
    }

    @Test
    fun aUsedNameShowsAnErrorAndIsNotStored() {
        val viewModel = editor()

        viewModel.changeName("CABLE")
        harness.settle()

        assertThat(viewModel.uiState.value.nameError).isEqualTo(NameError.DUPLICATE)
        assertThat(own()).isEmpty()
    }

    @Test
    fun aTypeThatNoLongerExistsIsReportedAsMissing() {
        data.update(stored("cable").copy(deletedAt = MasterDataFixture.NOW))

        assertThat(editor(opened("cable")).uiState.value.missing).isEqualTo(true)
    }

    @Test
    fun theListHoldsTheTypesThatAreNotArchivedByName() =
        runBlocking {
            data.update(stored("cable").copy(archived = true))
            Dispatchers.setMain(Dispatchers.Unconfined)
            val viewModel =
                harness.register(
                    "list",
                    EquipmentListViewModel(data.equipmentRepository, data.preferences, SavedStateHandle()),
                )

            viewModel.uiState.test {
                var state = awaitItem()
                while (state.equipment.isEmpty()) state = awaitItem()

                assertThat(state.equipment.map { it.name }).containsExactly(
                    "Barbell",
                    "Bodyweight",
                    "Dumbbell",
                    "Exercise Bike",
                    "EZ Bar",
                    "Kettlebell",
                    "Machine",
                    "Resistance Band",
                    "Rowing Machine",
                    "Smith Machine",
                    "Trap Bar",
                    "Treadmill",
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun anOverLongSyncedNameIsCutInTheListButNotInTheEditor() {
        val long = "x".repeat(50)
        data.update(stored("barbell").copy(name = long))
        val list =
            harness.register(
                "list",
                EquipmentListViewModel(data.equipmentRepository, data.preferences, SavedStateHandle()),
            )
        val collector = CoroutineScope(Dispatchers.Unconfined)
        collector.launch { list.uiState.collect() }
        harness.awaitTrue {
            list.uiState.value.equipment
                .isNotEmpty()
        }

        assertThat(
            list.uiState.value.equipment
                .single { it.id == equipmentId("barbell") }
                .name,
        ).isEqualTo("x".repeat(40) + "…")
        assertThat(editor(opened("barbell")).uiState.value.name).isEqualTo(long)
        assertThat(stored("barbell").name).isEqualTo(long)
        collector.cancel()
    }
}
