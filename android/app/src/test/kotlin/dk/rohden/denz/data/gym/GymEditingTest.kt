package dk.rohden.denz.data.gym

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.sync.isDirty
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.gymEquipmentRow
import dk.rohden.denz.testing.gymPlateRow
import dk.rohden.denz.testing.gymRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Creating, renaming, choosing and deleting gyms, on a device with no account and no network. */
@RunWith(RobolectricTestRunner::class)
class GymEditingTest {
    private val data = MasterDataFixture().apply { seed() }
    private val myGym = data.storedGyms().single().id

    private val barbell = gymEquipmentRow("central", equipmentId("barbell"))
    private val plate = gymPlateRow("central", 5_000)

    @After
    fun close() = data.close()

    private fun save(
        id: String,
        name: String,
    ) {
        data.gymRepository.saveName(id, name)
        data.awaitWrites()
    }

    private fun setDefault(id: String) {
        data.gymRepository.setDefault(id)
        data.awaitWrites()
    }

    private fun delete(id: String) = runBlocking(Dispatchers.IO) { data.gymRepository.delete(id) }

    private fun restore(deleted: DeletedGym) = runBlocking(Dispatchers.IO) { data.gymRepository.restore(deleted) }

    private fun defaultName() = data.gymOverviews().single { it.isDefault }.name

    private fun addCentralWithInventory() {
        data.insert(gymRow("central", "Central", everythingAvailable = false))
        data.insert(barbell)
        data.insert(plate)
    }

    @Test
    fun aNewGymHasEverythingAvailableAndUnlimitedPlatesAndIsNotTheDefault() {
        save("home", "  Home ")

        val stored = checkNotNull(data.gymRow("home"))
        assertThat(stored.name).isEqualTo("Home")
        assertThat(stored.everythingAvailable).isTrue()
        assertThat(stored.platesUnlimited).isTrue()
        assertThat(stored.defaultKey).isNull()
        assertThat(stored.isDirty()).isTrue()
        assertThat(defaultName()).isEqualTo("My gym")
        assertThat(data.preferencesRow()?.defaultGymId).isNull()
    }

    @Test
    fun savingTheNameOfAStoredGymRenamesIt() {
        save("home", "Home")

        save("home", "Home gym")

        val stored = checkNotNull(data.gymRow("home"))
        assertThat(stored.name).isEqualTo("Home gym")
        assertThat(stored.localRevision).isEqualTo(2)
        assertThat(data.storedGyms().size).isEqualTo(2)
    }

    @Test
    fun anInvalidOrTakenNameIsNotStored() {
        save("home", "Home")

        save("second", "HOME")
        save("second", "a".repeat(41))
        save("home", "My GYM")
        save("home", "   ")

        assertThat(data.gymRow("second")).isNull()
        assertThat(data.gymRow("home")?.name).isEqualTo("Home")
    }

    @Test
    fun aDeletedGymStaysDeletedWhenItsNameIsSaved() {
        save("home", "Home")
        delete("home")

        save("home", "Back again")

        assertThat(data.gymRow("home")?.name).isEqualTo("Home")
        assertThat(data.gymRow("home")?.deletedAt).isNotNull()
    }

    @Test
    fun settingAGymAsDefaultStoresTheChoiceAndMovesTheDefault() {
        save("home", "Home")

        setDefault("home")

        val preferences = checkNotNull(data.preferencesRow())
        assertThat(preferences.defaultGymId).isEqualTo("home")
        assertThat(preferences.isDirty()).isTrue()
        assertThat(data.gymOverviews().filter { it.isDefault }.map { it.name }).containsExactly("Home")
    }

    @Test
    fun aDeletedGymCannotBecomeTheDefault() {
        save("home", "Home")
        delete("home")

        setDefault("home")

        assertThat(data.preferencesRow()?.defaultGymId).isNull()
        assertThat(defaultName()).isEqualTo("My gym")
    }

    @Test
    fun theDefaultGymIsNotDeleted() {
        addCentralWithInventory()

        assertThat(delete(myGym)).isNull()
        setDefault("central")
        assertThat(delete("central")).isNull()

        assertThat(data.gymRow(myGym)?.deletedAt).isNull()
        assertThat(data.gymRow("central")?.deletedAt).isNull()
        assertThat(data.gymEquipmentRows(barbell.id).single().deletedAt).isNull()
        assertThat(data.gymPlateRows(plate.id).single().deletedAt).isNull()
    }

    @Test
    fun aGymIsDeletedWithItsInventoryAndPlatesAndKeptForUpload() {
        addCentralWithInventory()

        delete("central")

        val gym = checkNotNull(data.gymRow("central"))
        assertThat(gym.deletedAt).isNotNull()
        assertThat(gym.isDirty()).isTrue()
        val equipment = data.gymEquipmentRows(barbell.id).single()
        assertThat(equipment.deletedAt).isNotNull()
        assertThat(equipment.isDirty()).isTrue()
        val storedPlate = data.gymPlateRows(plate.id).single()
        assertThat(storedPlate.deletedAt).isNotNull()
        assertThat(storedPlate.isDirty()).isTrue()
        assertThat(data.gymOverviews().map { it.name }).containsExactly("My gym")
    }

    @Test
    fun undoBringsTheGymBackWithItsInventoryAndPlates() {
        addCentralWithInventory()
        val deleted = checkNotNull(delete("central"))

        assertThat(restore(deleted)).isTrue()

        assertThat(data.gymRow("central")?.deletedAt).isNull()
        assertThat(data.gymEquipmentRows(barbell.id).single().deletedAt).isNull()
        assertThat(data.gymPlateRows(plate.id).single().deletedAt).isNull()
        assertThat(data.gymPlateRows(plate.id).single().pairs).isEqualTo(2)
        assertThat(data.gymOverviews().single { it.id == "central" }.availableTypes).isEqualTo(1)
    }

    @Test
    fun undoIsRefusedWhenAnotherGymHasTakenTheName() {
        addCentralWithInventory()
        val deleted = checkNotNull(delete("central"))
        save("other", "CENTRAL")
        val other = checkNotNull(data.gymRow("other"))

        assertThat(restore(deleted)).isFalse()

        assertThat(data.gymRow("central")?.deletedAt).isNotNull()
        assertThat(data.gymEquipmentRows(barbell.id).single().deletedAt).isNotNull()
        assertThat(data.gymPlateRows(plate.id).single().deletedAt).isNotNull()
        assertThat(data.gymRow("other")).isEqualTo(other)
    }

    @Test
    fun aGymThatIsNotThereCannotBecomeTheDefault() {
        setDefault("nowhere")

        assertThat(data.preferencesRow()?.defaultGymId).isNull()
    }

    @Test
    fun aSecondDeleteOfTheSameGymDoesNothing() {
        addCentralWithInventory()
        delete("central")

        assertThat(delete("central")).isNull()
    }

    @Test
    fun noGymsLeftIsAnEmptyList() {
        data.database.openHelper.writableDatabase
            .execSQL("UPDATE gym SET deleted_at = 1")

        assertThat(data.gymOverviews()).isEmpty()
        assertThat(data.gymOverviews().any { it.isDefault }).isFalse()
    }
}
