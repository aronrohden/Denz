package dk.rohden.denz.domain.gym

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import org.junit.Test

private const val BARBELL = "a-barbell"
private const val CABLE = "b-cable"
private const val DUMBBELL = "c-dumbbell"
private const val BODYWEIGHT = "d-bodyweight"

class GymSupportTest {
    private val equipment =
        listOf(
            SupportEquipment(DUMBBELL, "Dumbbell", "equipment.dumbbell"),
            SupportEquipment(CABLE, "Cable", "equipment.cable"),
            SupportEquipment(BARBELL, "Barbell", "equipment.barbell"),
            SupportEquipment(BODYWEIGHT, "Bodyweight", BODYWEIGHT_KEY),
        )
    private val central = SupportGym("central", "Central", isDefault = false, everythingAvailable = true)
    private val home = SupportGym("home", "Home", isDefault = false, everythingAvailable = false)
    private val inventories = mapOf(home.id to setOf(DUMBBELL))

    private fun support(
        vararg required: String,
        gyms: List<SupportGym> = listOf(home, central),
    ) = supportFor(required.toSet(), gyms, inventories, equipment)

    private fun supported(gym: SupportGym) = GymSupport(gym.id, gym.name, Support.Supported)

    private fun missing(
        gym: SupportGym,
        vararg ids: String,
    ) = GymSupport(gym.id, gym.name, Support.Missing(ids.toList()))

    @Test
    fun aGymThatMissesEquipmentNamesItByName() {
        assertThat(support(DUMBBELL, CABLE, BARBELL))
            .containsExactly(supported(central), missing(home, BARBELL, CABLE))
    }

    @Test
    fun theDefaultGymComesFirstAndTheOthersByName() {
        val annex = SupportGym("annex", "annex", isDefault = false, everythingAvailable = true)
        val chosen = home.copy(isDefault = true)

        assertThat(support(gyms = listOf(central, annex, chosen)).map { it.name })
            .containsExactly("Home", "annex", "Central")
    }

    @Test
    fun nothingRequiredIsSupportedEverywhere() {
        assertThat(support()).containsExactly(supported(central), supported(home))
    }

    @Test
    fun bodyweightIsAvailableAtEveryGym() {
        assertThat(support(BODYWEIGHT)).containsExactly(supported(central), supported(home))
    }

    @Test
    fun aRequiredTypeThatIsDeletedOrUnknownIsIgnored() {
        assertThat(support("deleted", DUMBBELL)).containsExactly(supported(central), supported(home))
    }

    @Test
    fun aConfiguredGymWithoutRowsMissesEveryRequiredType() {
        val empty = SupportGym("empty", "Empty", isDefault = false, everythingAvailable = false)

        assertThat(support(CABLE, gyms = listOf(empty))).containsExactly(missing(empty, CABLE))
    }

    @Test
    fun withNoGymLeftTheStandInWithEverythingAvailableSupportsIt() {
        assertThat(support(BARBELL, gyms = emptyList()).single())
            .isEqualTo(GymSupport(gymId = null, name = null, support = Support.Supported))
    }
}
