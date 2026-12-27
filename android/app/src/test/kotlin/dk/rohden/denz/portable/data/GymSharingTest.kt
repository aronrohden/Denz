package dk.rohden.denz.portable.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.doesNotContain
import assertk.assertions.endsWith
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.data.gym.DeletedGym
import dk.rohden.denz.data.masterdata.NewEquipment
import dk.rohden.denz.data.masterdata.newEquipment
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.portable.PortableError
import dk.rohden.denz.domain.portable.PortableFileV2
import dk.rohden.denz.domain.portable.PortableJson
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.ShadowShareProvider
import dk.rohden.denz.testing.accepted
import dk.rohden.denz.testing.gymEquipmentRow
import dk.rohden.denz.testing.gymPlateRow
import dk.rohden.denz.testing.gymRow
import dk.rohden.denz.testing.passesImportChecks
import dk.rohden.denz.testing.portableResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Locale

private val EIGHT =
    listOf("barbell", "dumbbell", "kettlebell", "machine", "cable", "smith_machine", "ez_bar", "trap_bar")

/** Gyms through the whole export and import of files, over real storage and without network. */
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowShareProvider::class], instrumentedPackages = ["androidx.core.content"])
class GymSharingTest {
    private val data = MasterDataFixture().apply { seed() }
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val startLocale = Locale.getDefault()
    private val defaultGymId = DefaultIds.of("gym", "gym.default")

    @After
    fun close() {
        Locale.setDefault(startLocale)
        data.close()
    }

    private fun share(id: String): String? = runBlocking(Dispatchers.IO) { data.gymSharing.share(id) }

    private fun bytes(id: String): ByteArray = ShadowShareProvider.bytes(context, checkNotNull(share(id)))

    private fun shared(id: String): PortableFileV2 =
        PortableJson.decode(bytes(id)).also { assertThat(passesImportChecks(it)).isTrue() }

    private fun plan(bytes: ByteArray): ImportPlan =
        runBlocking(Dispatchers.IO) { data.importing.planner.plan(accepted(bytes)) }

    private fun write(plan: ImportPlan): ImportResult =
        runBlocking(Dispatchers.IO) { data.importing.writer.write(plan) }

    private fun import(bytes: ByteArray): ImportReceipt = (write(plan(bytes)) as ImportResult.Saved).receipt

    private fun inventory(id: String) =
        runBlocking(Dispatchers.IO) {
            val dao = data.database.gymInventoryDao()
            dao.findLiveEquipment(id).sortedBy { it.equipmentId } to
                dao.findLivePlates(id).sortedByDescending { it.weightKg }
        }

    private fun values(id: String) =
        inventory(id).let { (equipment, plates) ->
            equipment.map {
                listOf(
                    it.equipmentId,
                    it.available,
                    it.rangeFromKg,
                    it.rangeToKg,
                    it.rangeStepKg,
                    it.barWeightKg,
                )
            } to plates.map { it.weightKg to it.pairs }
        }

    private fun defaultGymChoice() =
        runBlocking(Dispatchers.IO) {
            data.database
                .userPreferencesDao()
                .findLive()
                ?.defaultGymId
        }

    private fun choose(gymId: String) =
        runBlocking(Dispatchers.IO) {
            data.preferences.setDefaultGymId(gymId)
        }

    // Eight types of which one has a range and one a bar weight, one type it does not have and a removed plate.
    private fun addHome() {
        data.insert(gymRow("home", "Home", everythingAvailable = false))
        data.database.openHelper.writableDatabase
            .execSQL("UPDATE gym SET plates_unlimited = 0 WHERE id = 'home'")
        EIGHT.forEach {
            val row = gymEquipmentRow("home", equipmentId(it))
            data.insert(
                when (it) {
                    "dumbbell" -> row.copy(rangeFromKg = 2.0, rangeToKg = 40.0, rangeStepKg = 2.0)
                    "barbell" -> row.copy(barWeightKg = 15.0)
                    else -> row
                },
            )
        }
        data.insert(gymEquipmentRow("home", equipmentId("treadmill"), available = false))
        data.insert(gymPlateRow("home", 20_000, pairs = 2))
        data.insert(gymPlateRow("home", 1_134, pairs = 1))
        data.insert(gymPlateRow("home", 5_000, pairs = 0))
    }

    private fun addOwnEquipment(
        id: String,
        name: String,
    ) = runBlocking(Dispatchers.IO) {
        val values = NewEquipment(WeightConvention.Known.STACK, 5.0, true)
        data.database.equipmentDao().insert(listOf(newEquipment(id, name, values, MasterDataFixture.NOW)))
    }

    @Test
    fun theFileHoldsTheGymWithItsInventoryAndPlatesAndItsEquipment() {
        addHome()
        addOwnEquipment("sled", "Sled")
        addOwnEquipment("rope", "Rope")
        data.insert(gymEquipmentRow("home", "sled"), gymEquipmentRow("home", "rope", available = false))

        val uri = checkNotNull(share("home"))
        val file = shared("home")

        assertThat(uri).endsWith("Home.denz.json")
        assertThat(file.root?.type).isEqualTo("gym")
        val gym = file.gyms.single()
        assertThat(gym.name).isEqualTo("Home")
        assertThat(gym.everythingAvailable).isFalse()
        assertThat(gym.platesUnlimited).isFalse()
        val names = file.equipment.associate { it.ref to it.name }
        assertThat(gym.equipment.filter { it.available }.map { names.getValue(it.equipment) })
            .containsExactlyInAnyOrder(
                "Barbell",
                "Dumbbell",
                "Kettlebell",
                "Machine",
                "Cable",
                "Smith Machine",
                "EZ Bar",
                "Trap Bar",
                "Sled",
            )
        assertThat(gym.equipment.filterNot { it.available }.map { names.getValue(it.equipment) })
            .containsExactly("Treadmill")
        val dumbbell = gym.equipment.single { names[it.equipment] == "Dumbbell" }
        assertThat(listOf(dumbbell.rangeFromKg, dumbbell.rangeToKg, dumbbell.rangeStepKg))
            .containsExactly(2.0, 40.0, 2.0)
        assertThat(gym.equipment.single { names[it.equipment] == "Barbell" }.barWeightKg).isEqualTo(15.0)
        assertThat(gym.plates.map { it.weightKg to it.pairs }).containsExactly(20.0 to 2, 1.134 to 1)
        assertThat(file.equipment.single { it.name == "Sled" }.defaultKey).isNull()
        assertThat(file.equipment.single { it.name == "Cable" }.defaultKey).isEqualTo("equipment.cable")
    }

    @Test
    fun theFileSaysNothingOfTheDefaultChoiceIdsOrRemovedPlates() {
        addHome()
        choose("home")

        val text = bytes("home").decodeToString()
        val ofDefault = bytes(defaultGymId).decodeToString()

        for (value in listOf(""""home"""", equipmentId("barbell"), "2026", "Changed")) {
            assertThat(text).doesNotContain(value)
        }
        assertThat(text).doesNotContain(""""weightKg": 5.0""")
        for (value in listOf("gym.default", defaultGymId)) assertThat(ofDefault).doesNotContain(value)
        val keys = Regex(""""(\w+)":""").findAll(text).map { it.groupValues[1] }.toSet()
        val allowed =
            setOf(
                "format",
                "schemaVersion",
                "root",
                "type",
                "ref",
                "equipment",
                "defaultKey",
                "name",
                "defaultConvention",
                "defaultIncrementKg",
                "showInName",
                "gyms",
                "everythingAvailable",
                "platesUnlimited",
                "available",
                "rangeFromKg",
                "rangeToKg",
                "rangeStepKg",
                "barWeightKg",
                "plates",
                "weightKg",
                "pairs",
            )
        assertThat(keys - allowed).isEmpty()
    }

    @Test
    fun theSameGymGivesTheSameBytesInEveryRegionAndUnit() {
        addHome()
        val written = bytes("home").decodeToString()

        for ((locale, unit) in listOf("da-DK" to WeightUnit.LB, "en-US" to WeightUnit.KG)) {
            val language = Locale.forLanguageTag(locale)
            Locale.setDefault(language)
            RuntimeEnvironment.setQualifiers("${language.language}-r${language.country}")
            data.useWeightUnit(unit)

            assertThat(bytes("home").decodeToString(), name = "$locale $unit").isEqualTo(written)
        }
    }

    @Test
    fun aGymWithoutAUsableNameForAFileIsCalledDenzGym() {
        data.insert(gymRow("dots", "..."))

        assertThat(checkNotNull(share("dots"))).endsWith(
            "${context.getString(R.string.gym_share_file_name).replace(" ", "%20")}.denz.json",
        )
    }

    @Test
    fun aDeletedOrMissingGymIsNotShared() {
        data.insert(gymRow("central", "Central"))
        runBlocking { data.gymRepository.delete("central") }.also { assertThat(it).isNotNull() }

        assertThat(share("central")).isNull()
        assertThat(share("no-such-gym")).isNull()
    }

    @Test
    fun anImportedGymHasTheSameInventoryAndPlatesAndIsNotTheDefault() {
        addHome()
        choose(defaultGymId)
        val exported = bytes("home")
        val original = values("home")
        runBlocking { data.gymRepository.delete("home") }

        val plan = plan(exported)

        assertThat(plan.root.name).isEqualTo("Home")
        assertThat(plan.adds).containsExactly(GymLine("Home", 8))
        assertThat(data.storedGyms().map { it.name }).containsExactly("My gym")

        val receipt = (write(plan) as ImportResult.Saved).receipt

        val gym = data.storedGyms().single { it.id == receipt.rootId }
        assertThat(gym.name).isEqualTo("Home")
        assertThat(gym.id).isNotEqualTo("home")
        assertThat(gym.defaultKey).isNull()
        assertThat(gym.everythingAvailable).isFalse()
        assertThat(gym.platesUnlimited).isFalse()
        // The removed plate was not exported.
        assertThat(values(gym.id)).isEqualTo(original.first to original.second.filter { it.second > 0 })
        assertThat(inventory(gym.id).first.map { it.id }.toSet())
            .isEqualTo(
                (EIGHT + "treadmill")
                    .map { DefaultIds.derived("gym_equipment", gym.id, equipmentId(it)) }
                    .toSet(),
            )
        assertThat(inventory(gym.id).second.map { it.id }.toSet())
            .isEqualTo(setOf("20000", "1134").map { DefaultIds.derived("gym_plate", gym.id, it) }.toSet())
        assertThat(defaultGymChoice()).isEqualTo(defaultGymId)
        assertThat(data.gymOverviews().single { it.id == gym.id }.isDefault).isFalse()
        assertThat(bytes(gym.id).decodeToString()).isEqualTo(exported.decodeToString())
    }

    @Test
    fun aNumberOfGymsIsCountedInWords() {
        val label = data.gymHandler.countLabel

        assertThat(context.resources.getQuantityString(label, 1, "1")).isEqualTo("1 gym")
        assertThat(context.resources.getQuantityString(label, 2, "2")).isEqualTo("2 gyms")
    }

    @Test
    fun aUsedNameGetsTheNextNumber() {
        addHome()
        val exported = bytes("home")

        val second = import(exported)
        val third = import(exported)

        assertThat(second.rootName).isEqualTo("Home (2)")
        assertThat(third.rootName).isEqualTo("Home (3)")
        assertThat(data.storedGyms().map { it.name })
            .containsExactlyInAnyOrder("My gym", "Home", "Home (2)", "Home (3)")
    }

    @Test
    fun aLongUsedNameIsCutForItsNumber() {
        val name = "a".repeat(40)
        data.insert(gymRow("long", name.uppercase()))
        val file = portableResource("v2/gym-everything-available.denz.json").decodeToString()

        val receipt = import(file.replace("Central", name).encodeToByteArray())

        assertThat(receipt.rootName).isEqualTo("a".repeat(36) + " (2)")
    }

    @Test
    fun aNameTakenAfterThePreviewIsSaidBeforeAnythingIsSaved() {
        val exported = portableResource("v2/gym-configured.denz.json")
        val plan = plan(exported)
        data.insert(gymRow("meanwhile", "home"))

        assertThat(write(plan)).isEqualTo(ImportResult.Refused(PortableError.ContentChanged))
        assertThat(data.storedGyms().map { it.name }).containsExactlyInAnyOrder("My gym", "home")
        assertThat(plan(exported).root.name).isEqualTo("Home (2)")
    }

    @Test
    fun aFriendsDefaultGymIsASeparateGymAndTheOwnOneIsUnchanged() {
        val own = data.gymRow(defaultGymId)
        val friends =
            portableResource("v2/gym-configured.denz.json")
                .decodeToString()
                .replace(""""name": "Home"""", """"defaultKey": "gym.default", "name": "My gym"""")
                .encodeToByteArray()

        val receipt = import(friends)

        assertThat(receipt.rootName).isEqualTo("My gym (2)")
        assertThat(receipt.rootId).isNotEqualTo(defaultGymId)
        assertThat(data.gymRow(receipt.rootId)?.defaultKey).isNull()
        assertThat(inventory(receipt.rootId).first.size).isEqualTo(3)
        assertThat(data.gymRow(defaultGymId)).isEqualTo(own)
        assertThat(inventory(defaultGymId).first).isEmpty()
        assertThat(data.gymOverviews().single { it.isDefault }.id).isEqualTo(defaultGymId)
        assertThat(defaultGymChoice()).isNull()
    }

    @Test
    fun ownEquipmentIsMatchedByNameOrAdded() {
        val file = portableResource("v2/gym-custom-equipment.denz.json")
        val equipmentBefore = data.storedEquipment().size

        val plan = plan(file)
        val first = import(file)

        assertThat(plan.adds)
            .containsExactly(ItemCount(R.plurals.import_count_equipment, 1), GymLine("Garage", 1))
        val added = checkNotNull(data.equipmentNamed("Safety squat bar"))
        assertThat(first.created.getValue("equipment")).containsExactly(added.id)
        assertThat(inventory(first.rootId).first.single().equipmentId).isEqualTo(added.id)

        val again = plan(file)
        assertThat(again.uses).containsExactly(ItemCount(R.plurals.import_count_equipment, 1))
        write(again)
        assertThat(data.storedEquipment().size).isEqualTo(equipmentBefore + 1)
    }

    @Test
    fun twoItemsThatAreOneOfTheUsersGiveOneRow() {
        val file = PortableJson.decode(portableResource("v2/gym-custom-equipment.denz.json"))
        val entry =
            file.gyms
                .single()
                .equipment
                .single()
        val doubled =
            file.copy(
                equipment = file.equipment + file.equipment.single().copy(ref = "q2"),
                gyms =
                    listOf(
                        file.gyms.single().copy(
                            equipment = listOf(entry.copy(equipment = "q2", available = false), entry),
                        ),
                    ),
            )

        val receipt = import(PortableJson.encode(doubled))

        assertThat(inventory(receipt.rootId).first.single().available).isTrue()
    }

    @Test
    fun anEverythingAvailableGymSaysSoInThePreview() {
        val plan = plan(portableResource("v2/gym-everything-available.denz.json"))

        assertThat(plan.adds).containsExactly(GymLine("Central", null))
    }

    @Test
    fun undoTakesBackTheGymWithItsRowsAndTheEquipmentThatWasAdded() {
        val receipt = import(portableResource("v2/gym-custom-equipment.denz.json"))
        val rows = inventory(receipt.rootId).first.map { it.id }

        val undone = runBlocking(Dispatchers.IO) { data.importing.writer.undo(receipt) }

        assertThat(undone).isTrue()
        assertThat(data.gymRow(receipt.rootId)?.deletedAt).isNotNull()
        assertThat(data.gymEquipmentRows(*rows.toTypedArray()).single().deletedAt).isNotNull()
        assertThat(data.equipmentNamed("Safety squat bar")).isNull()
    }

    @Test
    fun anUndoAfterTheGymWasDeletedChangesNothingMore() {
        val receipt = import(portableResource("v2/gym-configured.denz.json"))
        val deleted: DeletedGym = checkNotNull(runBlocking { data.gymRepository.delete(receipt.rootId) })
        assertThat(deleted.plateRowIds.size).isEqualTo(2)

        val undone = runBlocking(Dispatchers.IO) { data.importing.writer.undo(receipt) }

        assertThat(undone).isTrue()
        assertThat(data.gymRow(receipt.rootId)?.localRevision).isEqualTo(2)
    }
}
