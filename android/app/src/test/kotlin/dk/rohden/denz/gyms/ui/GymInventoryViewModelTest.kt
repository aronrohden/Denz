package dk.rohden.denz.gyms.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.domain.gym.WeightRange
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.ViewModelHarness
import dk.rohden.denz.testing.gymEquipmentRow
import dk.rohden.denz.testing.gymRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.text.Collator
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class GymInventoryViewModelTest {
    private val data = MasterDataFixture().apply { seed() }
    private val harness = ViewModelHarness(data)
    private val viewModels = mutableListOf<GymEditorViewModel>()
    private val dumbbell = equipmentId("dumbbell")
    private val barbell = equipmentId("barbell")

    init {
        data.useWeightUnit(WeightUnit.KG)
        data.insert(gymRow("home", "Home", everythingAvailable = false))
        data.insert(gymEquipmentRow("home", dumbbell), gymEquipmentRow("home", barbell))
    }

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
        savedState: SavedStateHandle = SavedStateHandle(mapOf("gymId" to "home")),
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

    private fun GymEditorViewModel.inventory() = uiState.value.inventory

    private fun GymEditorViewModel.summary(id: String) = inventory().equipment.single { it.id == id }.summary

    private fun GymEditorViewModel.openDetail(id: String) {
        detail.open(id)
        harness.awaitTrue { inventory().detail?.equipmentId == id }
    }

    private fun row(id: String) = data.gymEquipmentRows(DefaultIds.derived("gym_equipment", "home", id)).single()

    @Test
    fun aDefaultStepThatTheLookupsIgnoreIsNotShown() {
        data.update(checkNotNull(data.equipmentRow(dumbbell)).copy(defaultIncrementKg = 0.002))

        val viewModel = editor()

        assertThat(viewModel.summary(dumbbell)).isEqualTo(EquipmentSummary.Available)
    }

    @Test
    fun aRangeIsStoredAShortWhileAfterTypingStops() {
        val viewModel = editor()
        viewModel.openDetail(dumbbell)

        viewModel.detail.changeRange("2", "40", "2", Locale.US)
        data.awaitWrites()
        assertThat(row(dumbbell).rangeToKg).isNull()
        harness.settle()

        assertThat(row(dumbbell).rangeToKg).isEqualTo(40.0)
        harness.awaitTrue { viewModel.summary(dumbbell) == EquipmentSummary.Range(WeightRange(2.0, 40.0, 2.0)) }
    }

    @Test
    fun aRangeThatTurnsInvalidBeforeItIsStoredIsNotStored() {
        val viewModel = editor()
        viewModel.openDetail(dumbbell)

        viewModel.detail.changeRange("2", "4", "2", Locale.US)
        viewModel.detail.changeRange("20", "4", "2", Locale.US)
        harness.settle()

        assertThat(row(dumbbell).rangeToKg).isNull()
    }

    @Test
    fun aRestoredProcessStoresTheTypedBarWeight() {
        val savedState = SavedStateHandle(mapOf("gymId" to "home"))
        val viewModel = editor(savedState)
        viewModel.openDetail(barbell)
        viewModel.detail.changeBarWeight("15", Locale.US)
        val kept = savedState.keys().associateWith { savedState.get<Any?>(it) }

        editor(SavedStateHandle(kept), key = "restored")
        data.awaitWrites()

        assertThat(row(barbell).barWeightKg).isEqualTo(15.0)
    }

    @Test
    fun switchingTheUnitShowsItWithoutRewritingWhatIsStored() {
        val viewModel = editor()
        viewModel.openDetail(dumbbell)
        viewModel.detail.changeRange("2", "40", "2", Locale.US)
        viewModel.detail.close()
        data.awaitWrites()
        val stored = row(dumbbell)

        data.useWeightUnit(WeightUnit.LB)
        harness.awaitTrue { viewModel.inventory().weightUnit == WeightUnit.LB }
        harness.settle()

        assertThat(row(dumbbell)).isEqualTo(stored)
        assertThat(viewModel.summary(dumbbell)).isEqualTo(EquipmentSummary.Range(WeightRange(2.0, 40.0, 2.0)))
    }

    @Test
    fun availableTypesComeFirstEachGroupByName() {
        val viewModel = editor()

        val rows = viewModel.inventory().equipment

        assertThat(rows.takeWhile { it.available }.map { it.name }).containsExactly("Barbell", "Dumbbell")
        val rest = rows.dropWhile { it.available }.map { it.name }
        assertThat(rest).isEqualTo(rest.sortedWith(Collator.getInstance()))
    }

    @Test
    fun anOverLongNameIsCutWithAnEllipsis() {
        data.insert(gymRow("long", "a".repeat(60)))

        val viewModel = editor(SavedStateHandle(mapOf("gymId" to "long")))

        assertThat(viewModel.uiState.value.name).isEqualTo("a".repeat(40) + "…")
        assertThat(data.gymRow("long")?.name).isEqualTo("a".repeat(60))
    }
}
