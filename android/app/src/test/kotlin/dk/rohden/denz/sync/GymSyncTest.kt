package dk.rohden.denz.sync

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.masterdata.NewEquipment
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.domain.gym.Plate
import dk.rohden.denz.domain.gym.WeightRange
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.SyncedGyms
import dk.rohden.denz.testing.later
import dk.rohden.denz.testing.syncAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val HOME = "home"
private const val CENTRAL = "central"
private const val CUSTOM_EQUIPMENT = "custom-equipment"
private val MY_GYM = DefaultIds.of("gym", "gym.default")

/** The sync scenarios of the gym spec, on two devices. */
@RunWith(RobolectricTestRunner::class)
class GymSyncTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val serverClock = MutableClock()
    private val server = FakeSyncServer(serverClock)
    private lateinit var phoneDevice: SyncDevice
    private lateinit var tabletDevice: SyncDevice
    private lateinit var phone: SyncedGyms
    private lateinit var tablet: SyncedGyms

    private val dumbbell = equipmentId("dumbbell")
    private val cable = equipmentId("cable")

    @Before
    fun open() {
        phoneDevice = SyncDevice(folder.root.resolve("phone"), server)
        tabletDevice = SyncDevice(folder.root.resolve("tablet"), server)
        phone = SyncedGyms(phoneDevice)
        tablet = SyncedGyms(tabletDevice)
    }

    @After
    fun close() {
        tabletDevice.close()
        phoneDevice.close()
    }

    @Test
    fun aRangeSetOnThePhoneIsShownOnTheTablet() =
        runTest {
            seedAndSignIn()
            addConfigured(HOME, "Home")

            later()
            phone.inventoryEditing.setRange(HOME, dumbbell, WeightRange(2.0, 40.0, 2.0))
            sync(phone, tablet)

            assertThat(tablet.equipment(HOME, dumbbell).range).isEqualTo(WeightRange(2.0, 40.0, 2.0))
            assertThat(tablet.weightsAt(HOME, dumbbell).profile.availableWeights())
                .isEqualTo((1..20).map { it * 2.0 })
        }

    @Test
    fun differentFieldsEditedOnTwoDevicesAreBothKept() =
        runTest {
            seedAndSignIn()
            addConfigured(HOME, "Home")

            later()
            phone.editing.saveName(HOME, "Garage")
            phone.inventoryEditing.setRange(HOME, dumbbell, WeightRange(2.0, 40.0, 2.0))
            tablet.inventoryEditing.setPlatesUnlimited(HOME, false)
            tablet.inventoryEditing.setAvailable(HOME, dumbbell, false)
            sync(phone, tablet, phone)

            listOf(phone, tablet).forEach {
                assertThat(it.names()).containsExactlyInAnyOrder("My gym", "Garage")
                assertThat(it.inventory(HOME)?.platesUnlimited).isEqualTo(false)
                val received = it.equipment(HOME, dumbbell)
                assertThat(received.available).isFalse()
                assertThat(received.range).isEqualTo(WeightRange(2.0, 40.0, 2.0))
            }
        }

    @Test
    fun theLaterDefaultWinsWhenTheEarlierChoiceSyncsFirst() = defaultChosenOnTwoDevices(laterSyncsFirst = false)

    @Test
    fun theLaterDefaultWinsWhenItSyncsFirst() = defaultChosenOnTwoDevices(laterSyncsFirst = true)

    private fun defaultChosenOnTwoDevices(laterSyncsFirst: Boolean) =
        runTest {
            seedAndSignIn()
            phone.editing.saveName(HOME, "Home")
            phone.editing.saveName(CENTRAL, "Central")
            sync(phone, tablet)

            later()
            phone.editing.setDefault(HOME)
            phone.await()
            later()
            tablet.editing.setDefault(CENTRAL)
            tablet.await()
            later()
            if (laterSyncsFirst) sync(tablet, phone, tablet) else sync(phone, tablet, phone)

            listOf(phone, tablet).forEach {
                assertThat(it.defaultNames()).containsExactly("Central")
                assertThat(it.storedChoice()).isEqualTo(CENTRAL)
            }
        }

    @Test
    fun cableMarkedOnBothDevicesIsListedOnce() =
        runTest {
            seedAndSignIn()
            addConfigured(HOME, "Home")
            phone.inventoryEditing.setAvailable(HOME, cable, false)
            sync(phone, tablet)
            assertThat(tablet.equipment(HOME, cable).available).isFalse()

            later()
            phone.inventoryEditing.setAvailable(HOME, cable, true)
            tablet.inventoryEditing.setAvailable(HOME, cable, true)
            sync(phone, tablet, phone)

            assertListedOnceAsAvailable(cable)
        }

    @Test
    fun aTypeWithoutARowMarkedOnBothDevicesIsStoredOnce() =
        runTest {
            seedAndSignIn()
            addConfigured(HOME, "Home")
            phone.library.equipment.saveName(CUSTOM_EQUIPMENT, "Safety squat bar", NewEquipment())
            sync(phone, tablet)
            listOf(phone, tablet).forEach { assertThat(it.rowsOf(CUSTOM_EQUIPMENT)).isEqualTo(0) }

            later()
            phone.inventoryEditing.setAvailable(HOME, CUSTOM_EQUIPMENT, true)
            tablet.inventoryEditing.setAvailable(HOME, CUSTOM_EQUIPMENT, true)
            sync(phone, tablet, phone)

            assertListedOnceAsAvailable(CUSTOM_EQUIPMENT)
        }

    @Test
    fun aPlateWeightAddedOnBothDevicesIsListedOnce() =
        runTest {
            seedAndSignIn()
            addConfigured(HOME, "Home")

            later()
            phone.inventoryEditing.setPlatePairs(HOME, 2.5, 1)
            phone.await()
            later()
            tablet.inventoryEditing.setPlatePairs(HOME, 2.5, 2)
            sync(phone, tablet, phone)

            listOf(phone, tablet).forEach {
                assertThat(it.plates(HOME)).containsExactly(Plate(2.5, 2))
                assertThat(it.storedRows("gym_plate")).isEqualTo(1)
            }
            assertThat(server.rows().count { it.type == "gym_plate" }).isEqualTo(1)
        }

    @Test
    fun aPlateRemovedOnOneDeviceCanBeAddedAgainOnTheOther() =
        runTest {
            seedAndSignIn()
            addConfigured(HOME, "Home")
            phone.inventoryEditing.setPlatePairs(HOME, 2.5, 2)
            sync(phone, tablet)
            later()
            phone.inventoryEditing.setPlatePairs(HOME, 2.5, 0)
            sync(phone, tablet)
            assertThat(tablet.plates(HOME)).isEmpty()

            later()
            tablet.inventoryEditing.setPlatePairs(HOME, 2.5, 1)
            sync(tablet, phone, tablet)

            listOf(phone, tablet).forEach {
                assertThat(it.plates(HOME)).containsExactly(Plate(2.5, 1))
                assertThat(it.storedRows("gym_plate")).isEqualTo(1)
                assertThat(it.storedRows("gym_plate", "deleted_at IS NOT NULL")).isEqualTo(0)
            }
        }

    @Test
    fun aDeletedGymStaysDeletedWhenTheDeletionSyncsFirst() = deletedGym(deletionFirst = true)

    @Test
    fun aDeletedGymStaysDeletedWhenTheRenameSyncsFirst() = deletedGym(deletionFirst = false)

    private fun deletedGym(deletionFirst: Boolean) =
        runTest {
            seedAndSignIn()
            addConfigured(CENTRAL, "Central")

            later()
            assertThat(phone.editing.delete(CENTRAL)).isNotNull()
            tablet.editing.saveName(CENTRAL, "Downtown")
            tablet.inventoryEditing.setPlatePairs(CENTRAL, 2.5, 1)
            tablet.await()
            later()
            if (deletionFirst) sync(phone, tablet, phone) else sync(tablet, phone, tablet)

            listOf(phone, tablet).forEach {
                assertThat(it.names()).containsExactly("My gym")
                assertThat(it.inventory(CENTRAL)).isNull()
            }
            assertThat(server.row("gym", CENTRAL)?.deletedAt).isNotNull()
        }

    @Test
    fun rowsThatArriveBeforeTheirGymStayHiddenUntilItArrives() =
        runTest {
            seedAndSignIn()
            phone.editing.saveName(HOME, "Home")
            phone.inventoryEditing.setEverythingAvailable(HOME, false)
            phone.inventoryEditing.setRange(HOME, dumbbell, WeightRange(2.0, 40.0, 2.0))
            phone.inventoryEditing.setPlatePairs(HOME, 2.5, 1)
            phone.await()
            phoneDevice.registry = SyncRegistry(SyncRegistry().types.filterNot { it.code == "gym" })
            sync(phone, tablet)

            assertThat(tablet.rowsOf(dumbbell)).isEqualTo(1)
            assertThat(tablet.storedRows("gym_plate")).isEqualTo(1)
            assertThat(tablet.names()).containsExactly("My gym")
            assertThat(tablet.inventory(HOME)).isNull()

            phoneDevice.registry = SyncRegistry()
            sync(phone, tablet)

            assertThat(tablet.names()).containsExactlyInAnyOrder("My gym", "Home")
            assertThat(tablet.equipment(HOME, dumbbell).range).isEqualTo(WeightRange(2.0, 40.0, 2.0))
            assertThat(tablet.plates(HOME)).containsExactly(Plate(2.5, 1))
        }

    @Test
    fun theUntouchedDefaultGymIsNeverUploadedAndExistsOnceOnEachDevice() =
        runTest {
            seedAndSignIn()

            assertThat(server.pushes.flatten().filter { it.type == "gym" }).isEmpty()
            assertThat(server.row("gym", MY_GYM)).isNull()
            listOf(phone, tablet).forEach {
                assertThat(it.names()).containsExactly("My gym")
                assertThat(it.defaultNames()).containsExactly("My gym")
                assertThat(it.storedRows("gym")).isEqualTo(1)
            }
        }

    @Test
    fun anEditedDefaultGymExistsOnceOnASecondDevice() =
        runTest {
            phone.seed()
            phoneDevice.signIn()
            later()
            phone.editing.saveName(MY_GYM, "Central")
            sync(phone)

            tablet.seed()
            tabletDevice.signIn()
            sync(tablet, phone)
            tablet.seed()

            listOf(phone, tablet).forEach {
                assertThat(it.names()).containsExactly("Central")
                assertThat(it.defaultNames()).containsExactly("Central")
                assertThat(it.storedRows("gym")).isEqualTo(1)
            }
        }

    @Test
    fun aDefaultDeletedOnAnotherDeviceGivesTheOldestRemainingGym() =
        runTest {
            seedAndSignIn()
            later()
            phone.editing.saveName(HOME, "Home")
            phone.await()
            later()
            phone.editing.saveName(CENTRAL, "Central")
            sync(phone, tablet)

            later()
            phone.editing.setDefault(HOME)
            phone.await()
            assertThat(phone.defaultNames()).containsExactly("Home")
            assertThat(tablet.editing.delete(HOME)).isNotNull()
            later()
            sync(tablet, phone, tablet)

            listOf(phone, tablet).forEach {
                assertThat(it.names()).containsExactlyInAnyOrder("My gym", "Central")
                assertThat(it.defaultNames()).containsExactly("My gym")
                assertThat(it.storedChoice()).isEqualTo(HOME)
            }
        }

    @Test
    fun withEveryGymDeletedThroughSyncLookupsStillAnswer() =
        runTest {
            seedAndSignIn()
            phone.editing.saveName(HOME, "Home")
            sync(phone, tablet)

            later()
            phone.editing.setDefault(HOME)
            assertThat(phone.editing.delete(MY_GYM)).isNotNull()
            assertThat(tablet.editing.delete(HOME)).isNotNull()
            later()
            sync(phone, tablet, phone)

            listOf(phone, tablet).forEach {
                assertThat(it.gyms()).isEmpty()
                val lookup = it.weightsAt(null, dumbbell)
                assertThat(lookup.available).isTrue()
                assertThat(lookup.profile.stepUp(20.0)).isEqualTo(22.0)
            }
        }

    @Test
    fun changesMadeSignedOutStayOnTheDeviceUntilSignIn() =
        runTest {
            phone.seed()
            later()
            phone.editing.saveName(HOME, "Hom")
            phone.editing.saveName(CENTRAL, "Central")
            phone.editing.saveName(HOME, "Home")
            phone.editing.setDefault(HOME)
            phone.inventoryEditing.setEverythingAvailable(HOME, false)
            phone.inventoryEditing.setPlatePairs(HOME, 2.5, 1)
            assertThat(phone.editing.delete(CENTRAL)).isNotNull()
            later()
            sync(phone)

            assertThat(server.requests).isEmpty()
            assertThat(phone.names()).containsExactlyInAnyOrder("My gym", "Home")
            assertThat(phone.defaultNames()).containsExactly("Home")

            phoneDevice.signIn()
            tablet.seed()
            tabletDevice.signIn()
            sync(phone, tablet)

            assertThat(tablet.names()).containsExactlyInAnyOrder("My gym", "Home")
            assertThat(tablet.defaultNames()).containsExactly("Home")
            assertThat(tablet.inventory(HOME)?.everythingAvailable).isEqualTo(false)
            assertThat(tablet.plates(HOME)).containsExactly(Plate(2.5, 1))
            assertThat(server.row("gym", CENTRAL)?.deletedAt).isNotNull()
        }

    private fun SyncedGyms.rowsOf(equipmentId: String) =
        storedRows("gym_equipment", "gym_id = '$HOME' AND equipment_id = '$equipmentId'")

    private suspend fun assertListedOnceAsAvailable(equipmentId: String) {
        listOf(phone, tablet).forEach {
            val listed = checkNotNull(it.inventory(HOME)).equipment.filter { row -> row.equipmentId == equipmentId }
            assertThat(listed.map { row -> row.available }).containsExactly(true)
            assertThat(it.rowsOf(equipmentId)).isEqualTo(1)
        }
        val id = DefaultIds.derived("gym_equipment", HOME, equipmentId)
        assertThat(server.rows().count { it.type == "gym_equipment" && it.id == id }).isEqualTo(1)
    }

    /** A gym with its own inventory, on both devices. */
    private suspend fun addConfigured(
        id: String,
        name: String,
    ) {
        phone.editing.saveName(id, name)
        phone.inventoryEditing.setEverythingAvailable(id, false)
        sync(phone, tablet)
    }

    private suspend fun seedAndSignIn() {
        phone.seed()
        tablet.seed()
        phoneDevice.signIn()
        tabletDevice.signIn()
        sync(phone, tablet)
    }

    private fun later() = later(serverClock, phoneDevice, tabletDevice)

    private suspend fun sync(vararg gyms: SyncedGyms) {
        gyms.forEach { it.await() }
        syncAll(*gyms.map { it.device }.toTypedArray())
    }
}
