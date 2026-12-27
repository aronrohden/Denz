package dk.rohden.denz.testing

import dk.rohden.denz.data.gym.EquipmentAtGym
import dk.rohden.denz.data.gym.GymEquipment
import dk.rohden.denz.data.gym.GymInventory
import dk.rohden.denz.data.gym.GymInventoryRepository
import dk.rohden.denz.data.gym.GymRepository
import dk.rohden.denz.data.gym.GymWeights
import dk.rohden.denz.domain.gym.Plate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first

/** The gyms of one device of the two-device harness, through the repositories the screens use. */
internal class SyncedGyms(
    val device: SyncDevice,
) {
    private val database get() = device.fixture.database

    val library = SyncedLibrary(device)
    val editing = GymRepository(database, device.fixture.preferences, device.fixture.queue, device.clock)
    val inventoryEditing = GymInventoryRepository(database, device.fixture.queue, device.clock)
    private val weights = GymWeights(database, device.fixture.preferences, Dispatchers.Default)

    /** Adds the default content, as the first launch does. */
    suspend fun seed() = library.seed()

    /** Returns once every write that was queued before is stored. */
    suspend fun await() = device.fixture.drain()

    suspend fun gyms() = editing.observe().first()

    suspend fun names() = gyms().map { it.name }

    suspend fun defaultNames() = gyms().filter { it.isDefault }.map { it.name }

    suspend fun inventory(gymId: String): GymInventory? = inventoryEditing.observe(gymId).first()

    suspend fun equipment(
        gymId: String,
        equipmentId: String,
    ): GymEquipment = checkNotNull(inventory(gymId)).equipment.single { it.equipmentId == equipmentId }

    suspend fun plates(gymId: String): List<Plate> = checkNotNull(inventory(gymId)).plates

    suspend fun weightsAt(
        gymId: String?,
        equipmentId: String,
    ): EquipmentAtGym = weights.snapshot(gymId, equipmentId)

    suspend fun storedChoice(): String? = database.userPreferencesDao().findLive()?.defaultGymId

    /** Every stored row of [table], deleted and hidden ones included. */
    fun storedRows(
        table: String,
        where: String = "1",
    ): Int =
        database.openHelper.readableDatabase
            .query("SELECT COUNT(*) FROM $table WHERE $where")
            .use { cursor ->
                cursor.moveToFirst()
                cursor.getInt(0)
            }
}
