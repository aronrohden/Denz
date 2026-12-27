package dk.rohden.denz.data.gym

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.gym.PlateLoad
import dk.rohden.denz.domain.gym.PlateResult
import dk.rohden.denz.domain.gym.PlateSet
import dk.rohden.denz.domain.gym.WeightProfile
import dk.rohden.denz.domain.gym.WeightRange
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.gymEquipmentRow
import dk.rohden.denz.testing.gymPlateRow
import dk.rohden.denz.testing.gymRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val HOME = "home"

@RunWith(RobolectricTestRunner::class)
class GymWeightsTest {
    private val data = MasterDataFixture().apply { seed() }
    private val weights = GymWeights(data.database, data.preferences, Dispatchers.Default)
    private val inventory = data.gymInventoryRepository
    private val dumbbell = equipmentId("dumbbell")
    private val barbell = equipmentId("barbell")
    private val cable = equipmentId("cable")

    @Before
    fun useKilograms() {
        data.useWeightUnit(WeightUnit.KG)
    }

    @After
    fun close() = data.close()

    private fun addHome(platesUnlimited: Boolean = true) =
        data.insert(gymRow(HOME, "Home", everythingAvailable = false).copy(platesUnlimited = platesUnlimited))

    private fun write(change: GymInventoryRepository.() -> Unit) {
        inventory.change()
        data.awaitWrites()
    }

    private fun snapshot(
        gymId: String?,
        equipmentId: String,
    ) = runBlocking(Dispatchers.IO) { weights.snapshot(gymId, equipmentId) }

    private fun bar(gymId: String?) = snapshot(gymId, barbell).profile as WeightProfile.Bar

    private fun defaultGym() = data.storedGyms().single()

    @Test
    fun aConfiguredRangeGivesItsWeights() {
        addHome()
        write { setAvailable(HOME, dumbbell, true) }
        write { setRange(HOME, dumbbell, WeightRange(2.0, 40.0, 2.0)) }

        val found = snapshot(HOME, dumbbell)

        assertThat(found.available).isTrue()
        assertThat(found.profile.availableWeights()).containsExactly(*(1..20).map { it * 2.0 }.toTypedArray())
    }

    @Test
    fun aLimitedPlateSetGivesTheBarWeights() {
        addHome()
        data.insert(gymEquipmentRow(HOME, barbell))
        write { setPlatesUnlimited(HOME, false) }
        listOf(20.0 to 2, 10.0 to 1, 5.0 to 1, 2.5 to 1).forEach { (weight, pairs) ->
            write { setPlatePairs(HOME, weight, pairs) }
        }

        val found = bar(HOME).availableWeights()

        assertThat(found.first()).isEqualTo(20.0)
        assertThat(found.last()).isEqualTo(135.0)
        assertThat(25.0 in found && 130.0 in found).isTrue()
    }

    @Test
    fun equipmentThatIsNotAvailableStillStepsByItsDefaultIncrement() {
        addHome()
        data.insert(
            gymEquipmentRow(HOME, cable, available = false)
                .copy(rangeFromKg = 1.0, rangeToKg = 9.0, rangeStepKg = 1.0),
        )

        val found = snapshot(HOME, cable)

        assertThat(found.available).isFalse()
        assertThat(found.profile).isEqualTo(WeightProfile.Increment(5.0))
        assertThat(found.profile.availableWeights().take(2)).containsExactly(5.0, 10.0)
        assertThat(snapshot(HOME, dumbbell).available).isFalse()
        assertThat(snapshot(HOME, equipmentId("bodyweight")).available).isTrue()
    }

    @Test
    fun theDefaultGymWithEverythingAvailableStepsByTheDefaultIncrement() {
        val found = snapshot(null, dumbbell)

        assertThat(defaultGym().everythingAvailable).isTrue()
        assertThat(found.available).isTrue()
        assertThat(found.profile.stepUp(20.0)).isEqualTo(22.0)
        assertThat(found.profile.stepDown(20.0)).isEqualTo(18.0)
    }

    @Test
    fun aResistanceBandHasNoSteps() {
        val found = snapshot(null, equipmentId("resistance_band")).profile

        assertThat(found.stepUp(10.0)).isNull()
        assertThat(found.stepDown(10.0)).isNull()
    }

    @Test
    fun everythingAvailableIgnoresTheKeptInventory() {
        data.insert(gymRow(HOME, "Home").copy(platesUnlimited = false))
        data.insert(gymEquipmentRow(HOME, barbell, available = false).copy(barWeightKg = 15.0))
        data.insert(gymPlateRow(HOME, 5_000))

        assertThat(snapshot(HOME, barbell).available).isTrue()
        assertThat(bar(HOME).barKg).isEqualTo(20.0)
        assertThat(bar(HOME).plates).isEqualTo(PlateSet.Unlimited(WeightUnit.KG))
    }

    @Test
    fun aChangedBarWeightIsUsedForPlateBreakdowns() {
        addHome()
        data.insert(gymEquipmentRow(HOME, barbell))

        write { setBarWeight(HOME, barbell, 15.0) }

        assertThat(bar(HOME).plates(55.0)).isEqualTo(PlateResult.Exact(PlateLoad(55.0, listOf(20.0))))
    }

    @Test
    fun aBrokenRangeFromSyncFallsBackToTheDefaultIncrement() {
        addHome()
        data.insert(gymEquipmentRow(HOME, dumbbell).copy(rangeFromKg = 2.0, rangeToKg = 40.0, rangeStepKg = 0.0))

        val found = snapshot(HOME, dumbbell)
        val stored = runBlocking(Dispatchers.IO) { inventory.observe(HOME).first() }
        val row = checkNotNull(stored).equipment.single { it.equipmentId == dumbbell }

        assertThat(found.available).isTrue()
        assertThat(found.profile.stepUp(20.0)).isEqualTo(22.0)
        assertThat(found.profile.stepDown(20.0)).isEqualTo(18.0)
        assertThat(row.range).isNull()
        assertThat(row.defaultIncrementKg).isEqualTo(2.0)
    }

    @Test
    fun onlyTheTwentyHeaviestSyncedPlatesAreUsed() {
        addHome(platesUnlimited = false)
        data.insert(gymEquipmentRow(HOME, barbell))
        data.insert(*(1..25).map { gymPlateRow(HOME, it * 500, pairs = 1) }.toTypedArray())

        val found = bar(HOME).availableWeights()

        assertThat(found[1]).isEqualTo(20.0 + 2 * 3)
        assertThat(found.last()).isEqualTo(20.0 + (6..25).sum())
    }

    @Test
    fun withNoGymLeftLookupsUseDefaultIncrementsAndUnlimitedPlates() {
        val gym = defaultGym().copy(deletedAt = MasterDataFixture.NOW)
        runBlocking(Dispatchers.IO) { data.database.gymDao().update(gym) }

        val found = snapshot(null, dumbbell)

        assertThat(found.available).isTrue()
        assertThat(found.profile).isEqualTo(WeightProfile.Increment(2.0))
        assertThat(bar(null).plates).isEqualTo(PlateSet.Unlimited(WeightUnit.KG))
        assertThat(bar(null).stepUp(60.0)).isEqualTo(62.5)
    }

    @Test
    fun aGymThatIsGoneAnswersAsOneWithEverythingAvailable() {
        assertThat(snapshot("gone", dumbbell).available).isTrue()
        assertThat(snapshot("gone", dumbbell).profile).isEqualTo(WeightProfile.Increment(2.0))
    }

    @Test
    fun equipmentThatIsNotThereHasNoWeights() {
        val found = snapshot(null, "missing")

        assertThat(found).isEqualTo(EquipmentAtGym(available = false, profile = WeightProfile.Free))
    }

    @Test
    fun theFlowFollowsTheGymDataTheDefaultChoiceAndTheUnit() {
        data.insert(gymRow(HOME, "Home", everythingAvailable = false))
        data.insert(gymEquipmentRow(HOME, barbell))

        runBlocking {
            weights.observe(null, barbell).test {
                assertThat((awaitItem().profile as WeightProfile.Bar).barKg).isEqualTo(20.0)

                data.gymRepository.setDefault(HOME)
                data.awaitWrites()
                inventory.setBarWeight(HOME, barbell, 15.0)
                assertThat((awaitItem().profile as WeightProfile.Bar).barKg).isEqualTo(15.0)

                data.preferences.setWeightUnit(WeightUnit.LB)
                assertThat((awaitItem().profile as WeightProfile.Bar).plates)
                    .isEqualTo(PlateSet.Unlimited(WeightUnit.LB))

                inventory.setAvailable(HOME, barbell, false)
                assertThat(awaitItem().available).isFalse()
            }
        }
    }

    @Test
    fun aChangeThatIsNotAboutTheProfileDoesNotBuildItAgain() {
        addHome()
        data.insert(gymEquipmentRow(HOME, barbell))

        runBlocking {
            weights.observe(HOME, barbell).test {
                assertThat(awaitItem().profile).isInstanceOf<WeightProfile.Bar>()

                data.gymRepository.saveName(HOME, "Cellar")
                data.awaitWrites()

                expectNoEvents()
            }
        }
    }
}
