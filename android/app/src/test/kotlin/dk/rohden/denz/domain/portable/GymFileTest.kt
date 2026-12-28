package dk.rohden.denz.domain.portable

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import dk.rohden.denz.domain.gym.Plate
import dk.rohden.denz.testing.portableResource
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** The gyms of version 2 of the format: what a file may hold and what an export puts in it. */
class GymFileTest {
    private val valid = portableResource("v2/gym-configured.denz.json").decodeToString()
    private val configured = formatReaders.getValue(2)(valid.encodeToByteArray())
    private val gym = configured.gyms.single()

    private fun read(
        bytes: ByteArray,
        readers: Map<Int, (ByteArray) -> PortableFileV3> = formatReaders,
    ) = runBlocking { readPortableFile(bytes, setOf(UnitType.EXERCISE, UnitType.GYM), readers = readers) }

    private fun errorOf(text: String) = (read(text.encodeToByteArray()) as? ReadResult.Refused)?.error

    private fun errorOf(file: PortableFileV3) = errorOf(PortableJson.encode(file).decodeToString())

    private fun errorWith(change: (GymV2) -> GymV2) = errorOf(configured.copy(gyms = listOf(change(gym))))

    private fun errorWithEntry(change: (GymEquipmentV2) -> GymEquipmentV2) =
        errorWith { it.copy(equipment = listOf(change(it.equipment.first()))) }

    private fun errorWithPlates(vararg plates: PlateV2) = errorWith { it.copy(plates = plates.toList()) }

    private fun changed(
        old: String,
        new: String,
    ): String {
        check(old in valid) { "No $old" }
        return valid.replace(old, new)
    }

    private fun invalid(category: InvalidCategory) = PortableError.Invalid(category)

    @Test
    fun theCommittedGymFilesAreAcceptedAndKeepTheirBytes() {
        for (name in listOf("configured", "everything-available", "custom-equipment")) {
            val bytes = portableResource("v2/gym-$name.denz.json")
            val file = (read(bytes) as ReadResult.Accepted).content.file

            assertThat(PortableJson.encode(file).decodeToString(), name = name)
                .isEqualTo(bytes.decodeToString().replace(""""schemaVersion": 2""", """"schemaVersion": 3"""))
        }
    }

    @Test
    fun aGymFileIsANewerVersionToAReaderOfVersionOneOnly() {
        val versionOne = formatReaders.filterKeys { it == 1 }

        assertThat(read(valid.encodeToByteArray(), versionOne))
            .isEqualTo(ReadResult.Refused(PortableError.NewerVersion))
    }

    @Test
    fun everyVersionOneFileStillImports() {
        for (name in listOf("v1/exercise.denz.json", "v2/sled-push.denz.json")) {
            assertThat(read(portableResource(name)), name = name).isInstanceOf<ReadResult.Accepted>()
        }
    }

    @Test
    fun aRangeThatBreaksTheRulesRejectsTheWholeFile() {
        fun range(
            from: Double?,
            to: Double?,
            step: Double?,
        ) = errorWithEntry { it.copy(rangeFromKg = from, rangeToKg = to, rangeStepKg = step) }

        assertThat(range(2.0, 500.0, 50.0)).isNull()
        assertThat(range(null, null, null)).isNull()
        val broken =
            listOf(
                Triple(40.0, 20.0, 2.0),
                Triple(2.0, 40.0, 0.0),
                Triple(2.0, 40.0, -2.0),
                Triple(2.0, 40.0, 50.5),
                Triple(2.0, 40.0, 0.000_001),
                Triple(0.0, 40.0, 2.0),
                Triple(2.0, 500.5, 2.0),
                Triple(null, 40.0, 2.0),
                Triple(2.0, null, 2.0),
                Triple(2.0, 40.0, null),
            )
        for ((from, to, step) in broken) {
            assertThat(range(from, to, step), name = "$from $to $step").isEqualTo(invalid(InvalidCategory.RANGE))
        }
    }

    @Test
    fun aBarWeightOrPlateOutOfRangeRejectsTheWholeFile() {
        for (bar in listOf(-1.0, 50.5)) {
            assertThat(errorWithEntry { it.copy(barWeightKg = bar) }, name = "$bar")
                .isEqualTo(invalid(InvalidCategory.RANGE))
        }
        assertThat(errorWithEntry { it.copy(barWeightKg = 0.0) }).isNull()
        val plates =
            listOf(
                PlateV2(0.0, 1),
                PlateV2(0.0001, 1),
                PlateV2(-5.0, 1),
                PlateV2(50.5, 1),
                PlateV2(1e300, 1),
                PlateV2(5.0, 0),
                PlateV2(5.0, 21),
                PlateV2(5.0, -1),
            )
        for (plate in plates) {
            assertThat(errorWithPlates(plate), name = "$plate").isEqualTo(invalid(InvalidCategory.RANGE))
        }
        assertThat(errorWithPlates(PlateV2(50.0, 20))).isNull()
    }

    @Test
    fun theSamePlateWeightTwiceRejectsTheWholeFile() {
        assertThat(errorWithPlates(PlateV2(5.0, 1), PlateV2(5.0002, 2))).isEqualTo(invalid(InvalidCategory.RANGE))
    }

    @Test
    fun moreThanTwentyPlateWeightsAreRefused() {
        fun plates(count: Int) = errorWith { it.copy(plates = List(count) { plate -> PlateV2(plate + 1.0, 1) }) }

        assertThat(plates(20)).isNull()
        assertThat(plates(21)).isEqualTo(PortableError.TooLarge)
    }

    @Test
    fun moreThanTwoHundredEquipmentEntriesAreRefused() {
        val entry = gym.equipment.first()

        assertThat(errorWith { it.copy(equipment = List(201) { entry }) }).isEqualTo(PortableError.TooLarge)
    }

    @Test
    fun anEquipmentReferenceThatIsNoEquipmentOfTheFileRejectsIt() {
        for (ref in listOf("q9", "g1", "")) {
            assertThat(errorWithEntry { it.copy(equipment = ref) }, name = ref)
                .isEqualTo(invalid(InvalidCategory.REFERENCE))
        }
        val twice = errorWith { it.copy(equipment = listOf(it.equipment.first(), it.equipment.first())) }
        assertThat(twice).isEqualTo(invalid(InvalidCategory.REFERENCE))
    }

    @Test
    fun aBadNameRejectsTheWholeFile() {
        for (name in listOf("", "   ", "a".repeat(41), "Ho\nme", "\u202EHome", "Home\u0007")) {
            assertThat(errorWith { it.copy(name = name) }, name = name).isEqualTo(invalid(InvalidCategory.TEXT))
        }
        assertThat(errorWith { it.copy(name = "a".repeat(40)) }).isNull()
    }

    @Test
    fun aValueThatIsNotAFiniteNumberOrNotOfItsTypeRejectsTheWholeFile() {
        val texts =
            listOf(
                changed(""""weightKg": 20.0""", """"weightKg": NaN"""),
                changed(""""rangeToKg": 40.0""", """"rangeToKg": Infinity"""),
                changed(""""rangeStepKg": 2.0""", """"rangeStepKg": 1e400"""),
                changed(""""barWeightKg": 15.0""", """"barWeightKg": "15""""),
                changed(""""pairs": 2""", """"pairs": 2.5"""),
                changed(""""available": false""", """"available": "false""""),
                changed(""""pairs": 2""", """"pairs": 2, "isDefault": true"""),
                changed(""""everythingAvailable": false,""", ""),
            )

        for (text in texts) assertThat(errorOf(text), name = text).isEqualTo(invalid(InvalidCategory.STRUCTURE))
    }

    @Test
    fun onlyTheRootGymAndTheEquipmentItRefersToAreKept() {
        val unused = EquipmentV1("q4", name = "Sled", defaultConvention = "stack", showInName = true)
        val file =
            configured.copy(
                equipment = configured.equipment + unused,
                gyms = listOf(gym, gym.copy(ref = "g2", name = "Other")),
            )

        assertThat((read(PortableJson.encode(file)) as ReadResult.Accepted).content.file).isEqualTo(configured)
    }

    private fun stored(
        ref: String,
        key: String?,
        available: Boolean = true,
        convention: String = "stack",
        from: Double? = null,
        bar: Double? = null,
    ) = StoredGymEquipment(
        StoredEquipment("id-$ref", ref, convention, null, true, key),
        available,
        from,
        from,
        from,
        bar,
    )

    private fun exported(
        name: String = "Home",
        equipment: List<StoredGymEquipment> = emptyList(),
        plates: List<Plate> = emptyList(),
    ) = gymShareFile(StoredGym(name, false, false, equipment, plates))

    @Test
    fun anExportLeavesOutWhatIsNotThereOrBreaksTheRules() {
        val file =
            exported(
                name = "H\u202Eome" + "a".repeat(50),
                equipment =
                    listOf(
                        stored("Cable", "equipment.cable", available = false, from = -1.0, bar = 99.0),
                        stored("Own gone", null, available = false),
                        stored("Own here", null),
                        stored("Unknown", null, convention = "telepathy"),
                    ),
                plates =
                    listOf(Plate(5.0, 0), Plate(10.0, 2), Plate(10.0002, 3), Plate(-1.0, 1), Plate(60.0, 1)),
            )
        val shared = file.gyms.single()

        assertThat(PortableValidator.validate(file)).isNull()
        assertThat(shared.name.length).isEqualTo(40)
        assertThat(file.equipment.map { it.name }).containsExactly("Cable", "Own here")
        assertThat(shared.equipment)
            .containsExactly(GymEquipmentV2("q1", false), GymEquipmentV2("q2", true))
        assertThat(shared.plates).containsExactly(PlateV2(10.0002, 3))
        assertThat(shared.defaultKey).isNull()
    }

    @Test
    fun anExportOfAGymWithoutEquipmentHasNone() {
        val file = exported()

        assertThat(file.equipment).isEmpty()
        assertThat(file.gyms.single().equipment).isEmpty()
        assertThat(PortableValidator.validate(file)).isNull()
    }
}
