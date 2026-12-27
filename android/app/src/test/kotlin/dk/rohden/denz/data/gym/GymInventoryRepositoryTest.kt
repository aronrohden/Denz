package dk.rohden.denz.data.gym

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.doesNotContain
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.masterdata.NewEquipment
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.data.sync.isDirty
import dk.rohden.denz.domain.gym.Plate
import dk.rohden.denz.domain.gym.WeightRange
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.gymEquipmentRow
import dk.rohden.denz.testing.gymPlateRow
import dk.rohden.denz.testing.gymRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val HOME = "home"

@RunWith(RobolectricTestRunner::class)
class GymInventoryRepositoryTest {
    private val data = MasterDataFixture().apply { seed() }
    private val repository = data.gymInventoryRepository
    private val dumbbell = equipmentId("dumbbell")
    private val cable = equipmentId("cable")
    private val barbell = equipmentId("barbell")

    @After
    fun close() = data.close()

    private fun addHome(everythingAvailable: Boolean = false) =
        data.insert(gymRow(HOME, "Home", everythingAvailable = everythingAvailable))

    private fun write(change: GymInventoryRepository.() -> Unit) {
        repository.change()
        data.awaitWrites()
    }

    private fun inventory() = checkNotNull(runBlocking(Dispatchers.IO) { repository.observe(HOME).first() })

    private fun equipment(id: String) = inventory().equipment.single { it.equipmentId == id }

    private fun row(equipmentId: String) =
        data.gymEquipmentRows(DefaultIds.derived("gym_equipment", HOME, equipmentId)).singleOrNull()

    private fun plateRows(grams: Int) = data.gymPlateRows(DefaultIds.derived("gym_plate", HOME, grams.toString()))

    private fun liveNonArchived() = data.storedEquipment().filterNot { it.archived }.map { it.id }

    @Test
    fun theFirstSwitchOffMakesEveryTypeThatIsNotArchivedAvailableWithoutDetails() {
        data.update(checkNotNull(data.equipmentRow(cable)).copy(archived = true))
        addHome(everythingAvailable = true)

        write { setEverythingAvailable(HOME, false) }

        assertThat(data.gymRow(HOME)?.everythingAvailable).isEqualTo(false)
        val stored = liveNonArchived().map { checkNotNull(row(it)) }
        assertThat(stored.all { it.available && it.rangeToKg == null && it.barWeightKg == null }).isTrue()
        assertThat(row(cable)).isNull()
        assertThat(inventory().equipment.all { it.available }).isTrue()
        assertThat(inventory().platesUnlimited).isTrue()
    }

    @Test
    fun switchingOnAndOffAgainKeepsTheRows() {
        addHome(everythingAvailable = true)
        write { setEverythingAvailable(HOME, false) }
        write { setAvailable(HOME, cable, false) }

        write { setEverythingAvailable(HOME, true) }
        write { setEverythingAvailable(HOME, false) }

        assertThat(row(cable)?.available).isEqualTo(false)
        assertThat(row(dumbbell)?.localRevision).isEqualTo(1)
    }

    @Test
    fun availabilityIsAFieldChangeOnTheDerivedRow() {
        addHome()

        write { setAvailable(HOME, cable, true) }
        write { setAvailable(HOME, cable, false) }

        val stored = checkNotNull(row(cable))
        assertThat(stored.available).isFalse()
        assertThat(stored.localRevision).isEqualTo(2)
        assertThat(stored.deletedAt).isNull()
        assertThat(stored.isDirty()).isTrue()
    }

    @Test
    fun aTypeCreatedLaterIsListedAsNotAvailable() {
        addHome(everythingAvailable = true)
        write { setEverythingAvailable(HOME, false) }

        data.equipmentRepository.saveName("squat-bar", "Safety squat bar", NewEquipment())
        data.awaitWrites()

        assertThat(equipment("squat-bar").available).isFalse()
    }

    @Test
    fun bodyweightAndDeletedTypesAreNotListed() {
        addHome(everythingAvailable = true)
        write { setEverythingAvailable(HOME, false) }
        data.update(checkNotNull(data.equipmentRow(cable)).copy(deletedAt = MasterDataFixture.NOW))

        val listed = inventory().equipment.map { it.equipmentId }

        assertThat(listed).doesNotContain(equipmentId("bodyweight"))
        assertThat(listed).doesNotContain(cable)
        assertThat(listed).contains(dumbbell)
    }

    @Test
    fun anArchivedTypeIsListedOnlyWhileItIsAvailable() {
        addHome()
        write { setAvailable(HOME, cable, true) }
        data.update(checkNotNull(data.equipmentRow(cable)).copy(archived = true))
        assertThat(inventory().equipment.map { it.equipmentId }).contains(cable)

        write { setAvailable(HOME, cable, false) }

        assertThat(inventory().equipment.map { it.equipmentId }).doesNotContain(cable)
    }

    @Test
    fun aRangeAndABarWeightAreStoredAndClearedAsFieldChanges() {
        addHome()
        write { setAvailable(HOME, dumbbell, true) }
        write { setAvailable(HOME, barbell, true) }

        write { setRange(HOME, dumbbell, WeightRange(2.0, 40.0, 2.0)) }
        write { setBarWeight(HOME, barbell, 15.0) }

        assertThat(row(dumbbell)?.rangeToKg).isEqualTo(40.0)
        assertThat(equipment(dumbbell).range).isEqualTo(WeightRange(2.0, 40.0, 2.0))
        assertThat(row(barbell)?.barWeightKg).isEqualTo(15.0)

        write { setRange(HOME, dumbbell, null) }
        write { setBarWeight(HOME, barbell, null) }

        assertThat(row(dumbbell)?.rangeFromKg).isNull()
        assertThat(row(dumbbell)?.rangeToKg).isNull()
        assertThat(row(dumbbell)?.rangeStepKg).isNull()
        assertThat(row(barbell)?.barWeightKg).isNull()
    }

    @Test
    fun storedValuesThatBreakTheRulesAreAbsent() {
        addHome()
        data.insert(
            gymEquipmentRow(HOME, dumbbell).copy(rangeFromKg = 2.0, rangeToKg = 40.0, rangeStepKg = 0.0),
        )
        data.insert(gymEquipmentRow(HOME, barbell).copy(barWeightKg = 400.0))
        data.insert(gymPlateRow(HOME, 90_000), gymPlateRow(HOME, 5_000, pairs = 99), gymPlateRow(HOME, 2_500))
        data.insert(gymEquipmentRow(HOME, "missing"))

        assertThat(equipment(dumbbell).range).isNull()
        assertThat(equipment(barbell).barWeightKg).isNull()
        assertThat(inventory().plates).containsExactly(Plate(2.5, 2))
        assertThat(inventory().equipment.map { it.equipmentId }).doesNotContain("missing")
    }

    @Test
    fun platesAreListedHeaviestFirst() {
        addHome()

        listOf(5.0, 20.0, 2.5, 10.0).forEach { write { setPlatePairs(HOME, it, 1) } }

        assertThat(inventory().plates.map { it.weightKg }).containsExactly(20.0, 10.0, 5.0, 2.5)
    }

    @Test
    fun removingAPlateAndAddingItAgainChangesTheSameRowAndNeverTombstonesIt() {
        addHome()
        write { setPlatePairs(HOME, 2.5, 1) }

        write { setPlatePairs(HOME, 2.5, 0) }

        val removed = plateRows(2_500).single()
        assertThat(removed.pairs).isEqualTo(0)
        assertThat(removed.deletedAt).isNull()
        assertThat(inventory().plates).isEmpty()

        write { setPlatePairs(HOME, 2.5, 2) }

        val added = plateRows(2_500).single()
        assertThat(added.pairs).isEqualTo(2)
        assertThat(added.deletedAt).isNull()
        assertThat(added.localRevision).isEqualTo(3)
        assertThat(inventory().plates).containsExactly(Plate(2.5, 2))
    }

    @Test
    fun aPlateWeightStoredTwiceIsListedOnceAndBothRowsChange() {
        addHome()
        data.insert(gymPlateRow(HOME, 2_500, pairs = 1))
        data.insert(gymPlateRow(HOME, 2_500, pairs = 3).copy(id = "synced-plate"))
        val derived = DefaultIds.derived("gym_plate", HOME, "2500")

        fun pairs() = data.gymPlateRows(derived, "synced-plate").map { it.pairs }

        assertThat(inventory().plates).containsExactly(Plate(2.5, 3))

        write { setPlatePairs(HOME, 2.5, 2) }
        assertThat(pairs()).containsExactly(2, 2)

        write { setPlatePairs(HOME, 2.5, 0) }
        assertThat(pairs()).containsExactly(0, 0)
        assertThat(inventory().plates).isEmpty()
    }

    @Test
    fun switchingOffLeavesADeletedRowDeletedAndAddsTheOthers() {
        addHome(everythingAvailable = true)
        data.insert(gymEquipmentRow(HOME, cable).copy(deletedAt = MasterDataFixture.NOW))

        write { setEverythingAvailable(HOME, false) }

        assertThat(data.gymRow(HOME)?.everythingAvailable).isEqualTo(false)
        assertThat(row(cable)?.deletedAt).isEqualTo(MasterDataFixture.NOW)
        val others = (liveNonArchived() - cable).map { checkNotNull(row(it)) }
        assertThat(others.all { it.available && it.deletedAt == null }).isTrue()
    }

    @Test
    fun aTwentyFirstPlateWeightIsNotAdded() {
        addHome()
        (1..20).forEach { write { setPlatePairs(HOME, it.toDouble(), 1) } }

        write { setPlatePairs(HOME, 21.0, 1) }

        assertThat(plateRows(21_000)).isEmpty()
        assertThat(inventory().plates).hasSize(20)
    }

    @Test
    fun unlimitedPlatesIsStored() {
        addHome()

        write { setPlatesUnlimited(HOME, false) }

        assertThat(data.gymRow(HOME)?.platesUnlimited).isEqualTo(false)
    }

    @Test
    fun aDeletedGymIsNotChanged() {
        data.insert(gymRow(HOME, "Home").copy(deletedAt = MasterDataFixture.NOW))

        write { setEverythingAvailable(HOME, false) }
        write { setAvailable(HOME, cable, true) }
        write { setPlatePairs(HOME, 2.5, 1) }

        assertThat(data.gymRow(HOME)?.everythingAvailable).isEqualTo(true)
        assertThat(row(cable)).isNull()
        assertThat(plateRows(2_500)).isEmpty()
    }

    @Test
    fun theSummaryCountDropsWithAvailability() {
        addHome(everythingAvailable = true)
        write { setEverythingAvailable(HOME, false) }
        val before = data.gymOverviews().single { it.id == HOME }.availableTypes

        write { setAvailable(HOME, cable, false) }

        assertThat(data.gymOverviews().single { it.id == HOME }.availableTypes).isEqualTo(before - 1)
        assertThat(inventory().equipment.filterNot { it.available }.map { it.equipmentId })
            .containsExactlyInAnyOrder(cable)
    }
}
