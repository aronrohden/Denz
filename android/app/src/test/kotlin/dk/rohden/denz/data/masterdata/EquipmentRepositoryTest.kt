package dk.rohden.denz.data.masterdata

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.testing.MasterDataFixture
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class EquipmentRepositoryTest {
    private val data = MasterDataFixture()
    private val repository = data.equipmentRepository

    @After
    fun close() = data.close()

    private fun save(
        id: String,
        name: String,
        values: NewEquipment = NewEquipment(),
    ) {
        repository.saveName(id, name, values)
        data.awaitWrites()
    }

    private fun row(id: String = "own") = checkNotNull(data.equipmentRow(id))

    @Test
    fun aNewTypeIsStoredAsTheUsersOwnAndWaitsForUpload() {
        save("own", " Safety squat bar ", NewEquipment(defaultIncrementKg = 2.5))

        val type = row()
        assertThat(type.name).isEqualTo("Safety squat bar")
        assertThat(type.defaultConvention).isEqualTo("total_incl_bar")
        assertThat(type.defaultIncrementKg).isEqualTo(2.5)
        assertThat(type.showInName).isEqualTo(true)
        assertThat(type.defaultKey).isNull()
        assertThat(type.localRevision).isEqualTo(1L)
        assertThat(type.syncedRevision).isEqualTo(0L)
    }

    @Test
    fun eachChangeSetsOnlyItsOwnChangeTime() {
        save("own", "Sled")

        repository.setDefaultConvention("own", WeightConvention.Known.STACK)
        repository.setDefaultIncrement("own", 1.25)
        repository.setShowInName("own", false)
        data.awaitWrites()

        val type = row()
        assertThat(type.defaultConvention).isEqualTo("stack")
        assertThat(type.defaultIncrementKg).isEqualTo(1.25)
        assertThat(type.showInName).isEqualTo(false)
        assertThat(type.nameChangedAt).isEqualTo(MasterDataFixture.NOW)
        assertThat(type.defaultConventionChangedAt).isEqualTo(MasterDataFixture.NOW.plusMillis(1))
        assertThat(type.defaultIncrementKgChangedAt).isEqualTo(MasterDataFixture.NOW.plusMillis(1))
        assertThat(type.showInNameChangedAt).isEqualTo(MasterDataFixture.NOW.plusMillis(1))
        assertThat(type.localRevision).isEqualTo(4L)
    }

    @Test
    fun anUnchangedValueWritesNothingAndARemovedIncrementIsStoredAsNone() {
        save("own", "Sled", NewEquipment(defaultIncrementKg = 5.0))

        repository.setDefaultIncrement("own", 5.0)
        repository.setShowInName("own", true)
        data.awaitWrites()
        assertThat(row().localRevision).isEqualTo(1L)

        repository.setDefaultIncrement("own", null)
        data.awaitWrites()
        assertThat(row().defaultIncrementKg).isNull()
    }

    @Test
    fun anInvalidOrUsedNameIsNotStored() {
        save("own", "Cable")

        save("other", "CABLE")
        save("third", "a".repeat(41))
        save("own", "  ")

        assertThat(data.storedEquipment().map { it.name }).containsExactly("Cable")
    }

    @Test
    fun aDeletedTypeIsNotBroughtBackByAWrite() {
        save("own", "Sled")
        data.update(row().copy(deletedAt = MasterDataFixture.NOW))

        save("own", "Sled")
        repository.setDefaultIncrement("own", 5.0)
        data.awaitWrites()

        assertThat(data.storedEquipment()).isEmpty()
        assertThat(data.equipmentRow("own")).isNotNull()
        assertThat(row().defaultIncrementKg).isNull()
    }

    @Test
    fun anUnknownConventionIsReadAsSuchAndKeptByOtherWrites() {
        save("own", "Sled")
        data.update(row().copy(defaultConvention = "banded"))

        save("own", "Big sled")
        repository.setDefaultIncrement("own", 5.0)
        repository.setShowInName("own", false)
        data.awaitWrites()

        assertThat(row().defaultConvention).isEqualTo("banded")
        assertThat(row().name).isEqualTo("Big sled")
        val read = runBlocking { repository.observe().first() }.single()
        assertThat(read.defaultConvention).isEqualTo(WeightConvention.Unknown("banded"))
    }
}
