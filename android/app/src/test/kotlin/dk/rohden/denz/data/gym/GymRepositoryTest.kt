package dk.rohden.denz.data.gym

import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.bundleFile
import dk.rohden.denz.testing.gymEquipmentRow
import dk.rohden.denz.testing.gymRow
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GymRepositoryTest {
    private val data = MasterDataFixture().apply { seed() }

    @After
    fun close() = data.close()

    private fun availableTypes(gymId: String) = data.gymOverviews().single { it.id == gymId }.availableTypes

    private fun slugs() = bundleFile.equipment.map { checkNotNull(it.defaultKey).removePrefix("equipment.") }

    @Test
    fun onlyAvailableTypesBesidesBodyweightAreCounted() {
        data.insert(gymRow("home", "Home", everythingAvailable = false))
        val (first, second, third) = slugs().filterNot { it == "bodyweight" }
        data.insert(
            gymEquipmentRow("home", equipmentId(first)),
            gymEquipmentRow("home", equipmentId(second)),
            gymEquipmentRow("home", equipmentId(third), available = false),
            gymEquipmentRow("home", equipmentId("bodyweight")),
            gymEquipmentRow("home", "not-arrived-yet"),
        )

        assertThat(availableTypes("home")).isEqualTo(2)
    }

    @Test
    fun aDeletedTypeIsNotCounted() {
        data.insert(gymRow("home", "Home", everythingAvailable = false))
        data.insert(gymEquipmentRow("home", equipmentId("barbell")))

        data.update(checkNotNull(data.equipmentRow(equipmentId("barbell"))).copy(deletedAt = MasterDataFixture.NOW))

        assertThat(availableTypes("home")).isEqualTo(0)
    }
}
