package dk.rohden.denz.sync

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.doesNotContain
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.masterdata.NewEquipment
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.domain.exercise.PbThreshold
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.optionId
import dk.rohden.denz.testing.MasterDataFixture.Companion.variationId
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.SyncedLibrary
import dk.rohden.denz.testing.later
import dk.rohden.denz.testing.starterBundle
import dk.rohden.denz.testing.syncAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val CUSTOM_GROUP = "custom-group"
private const val CUSTOM_EQUIPMENT = "custom-equipment"
private const val CUSTOM_VARIATION = "custom-variation"
private const val CUSTOM_EXERCISE = "custom-exercise"
private const val CUSTOM_OPTION = "custom-option"

/** The sync scenarios of the muscle group, equipment, variation and exercise library specs, on two devices. */
@RunWith(RobolectricTestRunner::class)
class MasterDataSyncTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val serverClock = MutableClock()
    private val server = FakeSyncServer(serverClock)
    private lateinit var phoneDevice: SyncDevice
    private lateinit var tabletDevice: SyncDevice
    private lateinit var phone: SyncedLibrary
    private lateinit var tablet: SyncedLibrary

    @Before
    fun open() {
        phoneDevice = SyncDevice(folder.root.resolve("phone"), server)
        tabletDevice = SyncDevice(folder.root.resolve("tablet"), server)
        phone = SyncedLibrary(phoneDevice)
        tablet = SyncedLibrary(tabletDevice)
    }

    @After
    fun close() {
        tabletDevice.close()
        phoneDevice.close()
    }

    @Test
    fun aDefaultGroupsRecoveryReachesTheOtherDevice() =
        runTest {
            seedAndSignIn()

            later()
            phone.muscleGroups.setRecoveryHours(defaultId("chest"), 72)
            phone.await()
            sync(phone, tablet)

            assertThat(tablet.muscleGroup(defaultId("chest"))?.recoveryHours).isEqualTo(72)
        }

    @Test
    fun differentFieldsOfAGroupEditedOnTwoDevicesAreBothKept() =
        runTest {
            seedAndSignIn()
            phone.muscleGroups.saveName(CUSTOM_GROUP, "Serratus", 48)
            phone.await()
            sync(phone, tablet)

            later()
            phone.muscleGroups.saveName(CUSTOM_GROUP, "Serratus anterior", 48)
            tablet.muscleGroups.setRecoveryHours(CUSTOM_GROUP, 24)
            phone.await()
            tablet.await()
            sync(phone, tablet, phone)

            listOf(phone, tablet).forEach {
                assertThat(it.muscleGroup(CUSTOM_GROUP)?.name).isEqualTo("Serratus anterior")
                assertThat(it.muscleGroup(CUSTOM_GROUP)?.recoveryHours).isEqualTo(24)
            }
        }

    @Test
    fun aDeletedGroupStaysDeletedWhenTheDeletionSyncsFirst() = deletedGroup(deletionFirst = true)

    @Test
    fun aDeletedGroupStaysDeletedWhenTheRenameSyncsFirst() = deletedGroup(deletionFirst = false)

    private fun deletedGroup(deletionFirst: Boolean) =
        runTest {
            seedAndSignIn()
            phone.muscleGroups.saveName(CUSTOM_GROUP, "Serratus", 48)
            phone.await()
            sync(phone, tablet)

            later()
            assertThat(phone.muscleGroups.items.delete(CUSTOM_GROUP)).isTrue()
            tablet.muscleGroups.saveName(CUSTOM_GROUP, "Serratus anterior", 48)
            tablet.await()
            later()
            if (deletionFirst) sync(phone, tablet, phone) else sync(tablet, phone, tablet)

            assertThat(phone.muscleGroup(CUSTOM_GROUP)).isNull()
            assertThat(tablet.muscleGroup(CUSTOM_GROUP)).isNull()
        }

    @Test
    fun aTagOnAGroupDeletedElsewhereIsDropped() =
        runTest {
            seedAndSignIn()
            phone.muscleGroups.saveName(CUSTOM_GROUP, "Serratus", 48)
            phone.await()
            sync(phone, tablet)

            later()
            assertThat(phone.muscleGroups.items.delete(CUSTOM_GROUP)).isTrue()
            tablet.exercises.setMuscles(exerciseId("chest_press"), listOf(defaultId("chest"), CUSTOM_GROUP))
            tablet.await()
            later()
            sync(phone, tablet, phone)

            listOf(phone, tablet).forEach {
                assertThat(it.muscleGroup(CUSTOM_GROUP)).isNull()
                val chestPress = it.exercise(exerciseId("chest_press"))
                assertThat(chestPress.muscles.map { muscle -> muscle.name }).containsExactly("Chest")
                val worked = it.exercises.observeMusclesWorked(chestPress.id).first()
                assertThat(worked.map { muscle -> muscle.id }).containsExactly(defaultId("chest"))
            }
        }

    @Test
    fun anIncrementChangedOnThePhoneReachesTheTablet() =
        runTest {
            seedAndSignIn()

            later()
            phone.equipment.setDefaultIncrement(equipmentId("dumbbell"), 2.5)
            phone.await()
            sync(phone, tablet)

            assertThat(tablet.equipmentType(equipmentId("dumbbell"))?.defaultIncrementKg).isEqualTo(2.5)
        }

    @Test
    fun theConventionTheNameSwitchAndTheArchiveStateSync() =
        runTest {
            seedAndSignIn()

            later()
            val kettlebell = equipmentId("kettlebell")
            phone.equipment.setDefaultConvention(kettlebell, WeightConvention.Known.PER_HAND)
            phone.equipment.setShowInName(kettlebell, false)
            phone.equipment.items.setArchived(kettlebell, true)
            phone.muscleGroups.items.setArchived(defaultId("neck"), true)
            phone.variations.items.setArchived(variationId("paused"), true)
            phone.exercises.setArchived(exerciseId("crunch"), true)
            phone.await()
            sync(phone, tablet)

            val received = checkNotNull(tablet.equipmentType(kettlebell))
            assertThat(received.defaultConvention).isEqualTo(WeightConvention.Known.PER_HAND)
            assertThat(received.showInName).isFalse()
            assertThat(received.archived).isTrue()
            assertThat(tablet.muscleGroup(defaultId("neck"))?.archived).isEqualTo(true)
            assertThat(tablet.variation(variationId("paused"))?.archived).isEqualTo(true)
            assertThat(tablet.exercise(exerciseId("crunch")).archived).isTrue()
        }

    @Test
    fun differentFieldsOfATypeEditedOnTwoDevicesAreBothKept() =
        runTest {
            seedAndSignIn()
            phone.equipment.saveName(CUSTOM_EQUIPMENT, "Sled", NewEquipment())
            phone.await()
            sync(phone, tablet)

            later()
            phone.equipment.saveName(CUSTOM_EQUIPMENT, "Prowler", NewEquipment())
            tablet.equipment.setDefaultIncrement(CUSTOM_EQUIPMENT, 5.0)
            phone.await()
            tablet.await()
            sync(phone, tablet, phone)

            listOf(phone, tablet).forEach {
                assertThat(it.equipmentType(CUSTOM_EQUIPMENT)?.name).isEqualTo("Prowler")
                assertThat(it.equipmentType(CUSTOM_EQUIPMENT)?.defaultIncrementKg).isEqualTo(5.0)
            }
        }

    @Test
    fun aDeletedTypeStaysDeletedOverAConcurrentEdit() =
        runTest {
            seedAndSignIn()
            phone.equipment.saveName(CUSTOM_EQUIPMENT, "Sled", NewEquipment())
            phone.await()
            sync(phone, tablet)

            later()
            assertThat(phone.equipment.items.delete(CUSTOM_EQUIPMENT)).isTrue()
            tablet.equipment.setDefaultIncrement(CUSTOM_EQUIPMENT, 5.0)
            tablet.await()
            later()
            sync(phone, tablet, phone)

            assertThat(phone.equipmentType(CUSTOM_EQUIPMENT)).isNull()
            assertThat(tablet.equipmentType(CUSTOM_EQUIPMENT)).isNull()
        }

    @Test
    fun aNewVariationIsOfferedOnTheOtherDevice() =
        runTest {
            seedAndSignIn()

            later()
            phone.variations.saveName(CUSTOM_VARIATION, "Deficit")
            phone.await()
            sync(phone, tablet)

            val offered = tablet.library().variations.filterNot { it.archived }
            assertThat(offered.singleOrNull { it.id == CUSTOM_VARIATION }?.name).isEqualTo("Deficit")
        }

    @Test
    fun aVariationDeletedElsewhereIsLeftOutOfTheName() =
        runTest {
            seedAndSignIn()
            phone.variations.saveName(CUSTOM_VARIATION, "Deficit")
            phone.await()
            sync(phone, tablet)

            later()
            assertThat(phone.variations.items.delete(CUSTOM_VARIATION)).isTrue()
            tablet.exercises.setVariations(exerciseId("deadlift"), listOf(CUSTOM_VARIATION))
            tablet.await()
            later()
            sync(phone, tablet, phone)

            listOf(phone, tablet).forEach {
                assertThat(it.variation(CUSTOM_VARIATION)).isNull()
                assertThat(it.exercise(exerciseId("deadlift")).name.full).isEqualTo("Deadlift")
            }
        }

    @Test
    fun aNewExerciseReachesTheOtherDeviceWithItsOption() =
        runTest {
            seedAndSignIn()

            later()
            addExercise(phone, "Landmine Press", equipmentId("barbell"))
            sync(phone, tablet)

            val received = tablet.exercise(CUSTOM_EXERCISE)
            assertThat(received.name.full).isEqualTo("Landmine Press")
            assertThat(received.options.map { it.equipmentName }).containsExactly("Barbell")
        }

    @Test
    fun aCooldownAndAThresholdChangedOnTwoDevicesAreBothKept() =
        runTest {
            seedAndSignIn()
            val barbell = optionId("chest_press", "barbell", "total_incl_bar")

            later()
            phone.exercises.setCooldown(exerciseId("chest_press"), 120)
            tablet.options.setPbMinReps(barbell, 8)
            phone.await()
            tablet.await()
            sync(phone, tablet, phone)

            listOf(phone, tablet).forEach {
                val chestPress = it.exercise(exerciseId("chest_press"))
                assertThat(chestPress.cooldownSeconds).isEqualTo(120)
                assertThat(chestPress.options.single { option -> option.id == barbell }.ownPbMinReps).isEqualTo(8)
            }
        }

    @Test
    fun aDeletedExerciseStaysDeletedOverAConcurrentRename() =
        runTest {
            seedAndSignIn()
            addExercise(phone, "Landmine Press", equipmentId("barbell"))
            sync(phone, tablet)

            later()
            assertThat(phone.exercises.delete(CUSTOM_EXERCISE)).isNotNull()
            tablet.exercises.saveMovement(CUSTOM_EXERCISE, "Landmine Push", NewExercise())
            tablet.await()
            later()
            sync(phone, tablet, phone)

            listOf(phone, tablet).forEach {
                assertThat(it.library().exercises.map { exercise -> exercise.id }).doesNotContain(CUSTOM_EXERCISE)
            }
        }

    // The exercise is held back by a sender that does not know the type yet, so its option arrives alone.
    @Test
    fun anOptionThatArrivesBeforeItsExerciseShowsNothingUntilTheExerciseArrives() =
        runTest {
            phoneDevice.signIn()
            tabletDevice.signIn()
            phone.equipment.saveName(CUSTOM_EQUIPMENT, "Landmine", NewEquipment())
            addExercise(phone, "Press", CUSTOM_EQUIPMENT)
            without("exercise")
            sync(phone, tablet)

            assertThat(tabletDevice.row("exercise_equipment_option", CUSTOM_OPTION)).isNotNull()
            val between = tablet.library()
            assertThat(between.exercises).isEmpty()
            assertThat(between.equipment).isEmpty()

            phoneDevice.registry = SyncRegistry()
            sync(phone, tablet)

            val received = tablet.exercise(CUSTOM_EXERCISE)
            assertThat(received.name.full).isEqualTo("Press")
            assertThat(received.options.map { it.equipmentName }).containsExactly("Landmine")
        }

    @Test
    fun aVariationThatArrivesAfterItsExerciseIsThenPartOfTheName() =
        runTest {
            phoneDevice.signIn()
            tabletDevice.signIn()
            phone.variations.saveName(CUSTOM_VARIATION, "Incline")
            phone.exercises.saveMovement(
                CUSTOM_EXERCISE,
                "Chest Press",
                NewExercise(variationIds = listOf(CUSTOM_VARIATION)),
            )
            phone.await()
            without("variation")
            sync(phone, tablet)

            assertThat(tablet.exercise(CUSTOM_EXERCISE).name.full).isEqualTo("Chest Press")

            phoneDevice.registry = SyncRegistry()
            sync(phone, tablet)

            assertThat(tablet.exercise(CUSTOM_EXERCISE).name.full).isEqualTo("Incline Chest Press")
        }

    @Test
    fun aVariationPickedOnBothDevicesIsShownOnce() =
        runTest {
            seedAndSignIn()
            val deadlift = exerciseId("deadlift")
            val seated = variationId("seated")

            later()
            phone.exercises.setVariations(deadlift, listOf(seated))
            tablet.exercises.setVariations(deadlift, listOf(seated, variationId("single_arm")))
            phone.await()
            tablet.await()
            sync(phone, tablet, phone)

            listOf(phone, tablet).forEach {
                assertThat(it.exercise(deadlift).variations.map { variation -> variation.name })
                    .containsExactly("Seated", "Single-Arm")
            }
        }

    @Test
    fun aPbDefaultSetOnThePhoneReachesTheTablet() =
        runTest {
            seedAndSignIn()

            later()
            phoneDevice.fixture.preferences.setPbMinRepsDefault(5)
            sync(phone, tablet)

            val preferences =
                tabletDevice.fixture
                    .userData()
                    .second
            assertThat(preferences?.pbMinRepsDefault).isEqualTo(5)
            val barbell = optionId("chest_press", "barbell", "total_incl_bar")
            val option = tablet.exercise(exerciseId("chest_press")).options.single { it.id == barbell }
            assertThat(option.pbThreshold).isEqualTo(PbThreshold.MinReps(5, followsDefault = true))
        }

    @Test
    fun muscleGroupChangesMadeSignedOutStayOnTheDeviceUntilSignIn() =
        signedOut(
            change = {
                muscleGroups.saveName(CUSTOM_GROUP, "Serratus", 48)
                muscleGroups.setRecoveryHours(defaultId("chest"), 72)
                await()
                assertThat(muscleGroups.items.delete(defaultId("neck"))).isTrue()
            },
            arrived = {
                assertThat(muscleGroup(CUSTOM_GROUP)?.name).isEqualTo("Serratus")
                assertThat(muscleGroup(defaultId("chest"))?.recoveryHours).isEqualTo(72)
                assertThat(muscleGroup(defaultId("neck"))).isNull()
            },
        )

    @Test
    fun equipmentChangesMadeSignedOutStayOnTheDeviceUntilSignIn() =
        signedOut(
            change = {
                equipment.saveName(CUSTOM_EQUIPMENT, "Sled", NewEquipment())
                equipment.setDefaultIncrement(equipmentId("dumbbell"), 2.5)
                await()
                assertThat(equipment.items.delete(equipmentId("resistance_band"))).isFalse()
                equipment.saveName("unused", "Sandbag", NewEquipment())
                await()
                assertThat(equipment.items.delete("unused")).isTrue()
            },
            arrived = {
                assertThat(equipmentType(CUSTOM_EQUIPMENT)?.name).isEqualTo("Sled")
                assertThat(equipmentType(equipmentId("dumbbell"))?.defaultIncrementKg).isEqualTo(2.5)
                assertThat(equipmentType("unused")).isNull()
            },
        )

    @Test
    fun variationChangesMadeSignedOutStayOnTheDeviceUntilSignIn() =
        signedOut(
            change = {
                variations.saveName(CUSTOM_VARIATION, "Deficit")
                variations.saveName(variationId("eccentric"), "Negative")
                await()
                assertThat(variations.items.delete(variationId("paused"))).isTrue()
            },
            arrived = {
                assertThat(variation(CUSTOM_VARIATION)?.name).isEqualTo("Deficit")
                assertThat(variation(variationId("eccentric"))?.name).isEqualTo("Negative")
                assertThat(variation(variationId("paused"))).isNull()
            },
        )

    @Test
    fun libraryChangesMadeSignedOutStayOnTheDeviceUntilSignIn() =
        signedOut(
            change = {
                addExercise(this, "Landmine Press", equipmentId("barbell"))
                exercises.setCooldown(exerciseId("chest_press"), 180)
                await()
                assertThat(exercises.delete(exerciseId("crunch"))).isNotNull()
            },
            arrived = {
                assertThat(exercise(CUSTOM_EXERCISE).options.map { it.equipmentName }).containsExactly("Barbell")
                assertThat(exercise(exerciseId("chest_press")).cooldownSeconds).isEqualTo(180)
                assertThat(library().exercises.map { it.id }).doesNotContain(exerciseId("crunch"))
            },
        )

    private fun signedOut(
        change: suspend SyncedLibrary.() -> Unit,
        arrived: suspend SyncedLibrary.() -> Unit,
    ) = runTest {
        phone.seed(starterBundle())
        later()

        phone.change()
        later()
        sync(phone)

        assertThat(server.requests).isEmpty()

        phoneDevice.signIn()
        tablet.seed(starterBundle())
        tabletDevice.signIn()
        sync(phone, tablet)

        tablet.arrived()
    }

    private suspend fun addExercise(
        library: SyncedLibrary,
        movement: String,
        equipmentId: String,
    ) {
        val option = NewOption(CUSTOM_OPTION, equipmentId, WeightConvention.Known.TOTAL_INCL_BAR, 0)
        library.exercises.saveMovement(CUSTOM_EXERCISE, movement, NewExercise(options = listOf(option)))
        library.await()
    }

    private fun without(type: String) {
        phoneDevice.registry = SyncRegistry(SyncRegistry().types.filterNot { it.code == type })
    }

    private fun SyncDevice.row(
        type: String,
        id: String,
    ) = store.find(checkNotNull(registry.find(type)), id)

    private suspend fun seedAndSignIn() {
        phone.seed(starterBundle())
        tablet.seed(starterBundle())
        phoneDevice.signIn()
        tabletDevice.signIn()
        sync(phone, tablet)
    }

    private fun later() = later(serverClock, phoneDevice, tabletDevice)

    private suspend fun sync(vararg libraries: SyncedLibrary) = syncAll(*libraries.map { it.device }.toTypedArray())
}
