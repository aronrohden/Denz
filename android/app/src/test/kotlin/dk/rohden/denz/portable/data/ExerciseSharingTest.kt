package dk.rohden.denz.portable.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.doesNotContain
import assertk.assertions.endsWith
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention.Known.PER_HAND
import dk.rohden.denz.domain.exercise.WeightConvention.Known.TOTAL_INCL_BAR
import dk.rohden.denz.domain.portable.PortableFileV1
import dk.rohden.denz.domain.portable.PortableJson
import dk.rohden.denz.domain.portable.PortableValidator
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.variationId
import dk.rohden.denz.testing.ShadowShareProvider
import dk.rohden.denz.testing.passesImportChecks
import dk.rohden.denz.testing.portableResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowShareProvider::class], instrumentedPackages = ["androidx.core.content"])
class ExerciseSharingTest {
    private val data = MasterDataFixture().apply { seed() }
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val shareDirectory = File(context.cacheDir, "share")
    private val startLocale = Locale.getDefault()

    @After
    fun close() {
        Locale.setDefault(startLocale)
        data.close()
    }

    private fun share(id: String): String? = runBlocking(Dispatchers.IO) { data.sharing.share(id) }

    private fun bytes(uri: String): ByteArray = ShadowShareProvider.bytes(context, uri)

    private fun shared(id: String): PortableFileV1 =
        PortableJson.decode(bytes(checkNotNull(share(id)))).also { assertThat(passesImportChecks(it)).isTrue() }

    private fun add(
        id: String,
        movement: String,
        new: NewExercise,
    ) {
        data.exerciseRepository.saveMovement(id, movement, new)
        data.awaitWrites()
    }

    private fun barbell(
        exercise: String,
        distance: Double? = null,
    ) = NewOption("$exercise-option", equipmentId("barbell"), TOTAL_INCL_BAR, 0, pbMinDistanceM = distance)

    private fun addSledPush() {
        data.repository.saveName("serratus", "Serratus", 24)
        add(
            "sled",
            "Sled Push",
            NewExercise(
                muscleIds = listOf("serratus", defaultId("front_delts")),
                trackingType = TrackingType.Known.WEIGHT_DISTANCE,
                options = listOf(barbell("sled", distance = 1_500.0)),
            ),
        )
    }

    @Test
    fun theSameExerciseGivesTheSameBytesInEveryRegionAndUnit() {
        addSledPush()
        val golden = portableResource("golden/sled-push.denz.json").decodeToString()

        for ((locale, weight, distance) in listOf(
            Triple("da-DK", WeightUnit.LB, DistanceUnit.KM),
            Triple("en-US", WeightUnit.LB, DistanceUnit.MI),
            Triple("da-DK", WeightUnit.KG, DistanceUnit.KM),
            Triple("en-US", WeightUnit.KG, DistanceUnit.MI),
        )) {
            val language = Locale.forLanguageTag(locale)
            Locale.setDefault(language)
            RuntimeEnvironment.setQualifiers("${language.language}-r${language.country}")
            data.useWeightUnit(weight)
            data.useDistanceUnit(distance)

            val uri = checkNotNull(share("sled"))

            assertThat(uri).endsWith("Sled%20Push.denz.json")
            assertThat(bytes(uri).decodeToString(), name = "$locale $weight $distance").isEqualTo(golden)
        }
        val read = PortableJson.decode(golden.encodeToByteArray())
        assertThat(
            read.exercises
                .single()
                .options
                .single()
                .pbMinDistanceM,
        ).isEqualTo(1_500.0)
    }

    @Test
    fun theFileNamesTheRootAndRefersToItemsByItsOwnReferencesOnly() {
        add(
            "landmine",
            "Landmine Press",
            NewExercise(
                muscleIds = listOf(defaultId("front_delts"), defaultId("triceps")),
                options = listOf(barbell("landmine")),
            ),
        )

        val text = bytes(checkNotNull(share("landmine"))).decodeToString()
        val file = PortableJson.decode(text.encodeToByteArray())

        assertThat(file.format).isEqualTo("denz.share")
        assertThat(file.schemaVersion).isEqualTo(1)
        val root = file.exercises.single { it.ref == file.root?.ref }
        assertThat(root.movement).isEqualTo("Landmine Press")
        assertThat(file.muscleGroups.map { it.name }).containsExactly("Front delts", "Triceps")
        assertThat(file.equipment.map { it.name }).containsExactly("Barbell")
        assertThat(root.muscles).containsExactly("m1", "m2")
        for (id in listOf("landmine", defaultId("front_delts"), equipmentId("barbell"))) {
            assertThat(text).doesNotContain(id)
        }
    }

    @Test
    fun theFileCarriesThePartsOfTheNameAndNotTheGeneratedName() {
        add(
            "incline",
            "Chest Press",
            NewExercise(
                variationIds = listOf(variationId("incline")),
                alternateNames = listOf("Bench Press"),
                options = listOf(NewOption("incline-option", equipmentId("dumbbell"), PER_HAND, 0)),
            ),
        )

        val uri = checkNotNull(share("incline"))
        val file = PortableJson.decode(bytes(uri))

        val exercise = file.exercises.single()
        assertThat(exercise.movement).isEqualTo("Chest Press")
        assertThat(file.variations.map { it.name }).containsExactly("Incline")
        assertThat(exercise.variations).containsExactly("v1")
        assertThat(exercise.alsoKnownAs).isEqualTo("Bench Press")
        assertThat(bytes(uri).decodeToString()).doesNotContain("Incline Dumbbell Chest Press")
        // The file is called after the exercise without its equipment.
        assertThat(uri).endsWith("Incline%20Chest%20Press.denz.json")
    }

    @Test
    fun defaultItemsCarryTheirKeysAndOwnItemsNone() {
        addSledPush()

        val file = shared("sled")

        assertThat(file.muscleGroups.associate { it.name to it.defaultKey })
            .isEqualTo(mapOf("Front delts" to "muscle.front_delts", "Serratus" to null))
        assertThat(file.equipment.single().defaultKey).isEqualTo("equipment.barbell")
        assertThat(file.exercises.single().defaultKey).isNull()
        val chest = shared(exerciseId("chest_press"))
        assertThat(chest.exercises.single().defaultKey).isEqualTo("exercise.chest_press")
        assertThat(
            chest.exercises
                .single()
                .options
                .first()
                .defaultKey,
        ).isEqualTo("option.chest_press.barbell.total_incl_bar")
        assertThat(
            data
                .library()
                .exercises
                .single { it.id == exerciseId("chest_press") }
                .defaultKey,
        ).isEqualTo("exercise.chest_press")
    }

    @Test
    fun deletedAndMissingTagsAreLeftOutAsAreArchivedOptions() {
        add(
            "press",
            "Press",
            NewExercise(
                muscleIds = listOf(defaultId("chest"), defaultId("neck"), defaultId("triceps")),
                options =
                    listOf(
                        barbell("press"),
                        NewOption("press-dumbbell", equipmentId("dumbbell"), PER_HAND, 1),
                    ),
            ),
        )
        data.delete("Neck")
        data.update(checkNotNull(data.optionRow("press-dumbbell")).copy(archived = true))
        data.archive("Triceps")

        val file = shared("press")

        assertThat(file.muscleGroups.map { it.name }).containsExactly("Chest", "Triceps")
        assertThat(file.exercises.single().muscles).containsExactly("m1", "m2")
        assertThat(file.equipment.map { it.name }).containsExactly("Barbell")
        assertThat(
            file.exercises
                .single()
                .options.size,
        ).isEqualTo(1)
    }

    @Test
    fun valuesOffTheRulesAreAdjustedInTheFileOnly() {
        val movement = "Very long movement ".repeat(4).take(70)
        val names = (1..7).joinToString(", ") { "Name $it" }
        add("odd", "Odd", NewExercise(options = listOf(barbell("odd"))))
        data.update(
            checkNotNull(data.exerciseRow("odd"))
                .copy(movement = movement, alsoKnownAs = names, cooldownSeconds = 92.0),
        )
        data.update(checkNotNull(data.equipmentNamed("Barbell")).copy(defaultIncrementKg = 0.0))
        val rows = Triple(data.exerciseRow("odd"), data.equipmentNamed("Barbell"), data.optionRow("odd-option"))

        val file = shared("odd")

        val exercise = file.exercises.single()
        assertThat(exercise.movement).isEqualTo(movement.take(60).trim())
        assertThat(exercise.alsoKnownAs).isEqualTo("Name 1, Name 2, Name 3, Name 4, Name 5")
        assertThat(exercise.cooldownSeconds).isEqualTo(90)
        assertThat(file.equipment.single().defaultIncrementKg).isNull()
        assertThat(PortableValidator.validate(file)).isNull()
        assertThat(Triple(data.exerciseRow("odd"), data.equipmentNamed("Barbell"), data.optionRow("odd-option")))
            .isEqualTo(rows)
    }

    @Test
    fun unsafeCharactersChangeTheFileNameAndNotTheMovement() {
        add("row", "Row / Pull: 90°?", NewExercise())

        val uri = checkNotNull(share("row"))

        assertThat(sharedNames()).containsExactly("Row _ Pull_ 90°_.denz.json")
        assertThat(
            PortableJson
                .decode(bytes(uri))
                .exercises
                .single()
                .movement,
        ).isEqualTo("Row / Pull: 90°?")
    }

    @Test
    fun aLaterShareOfTheSameNameLeavesTheEarlierFileAsItWas() {
        add("first", "Row", NewExercise())
        add("second", "Row", NewExercise(cooldownSeconds = 30))

        val earlier = checkNotNull(share("first"))
        val before = bytes(earlier).decodeToString()
        val later = checkNotNull(share("second"))

        assertThat(later).isNotEqualTo(earlier)
        assertThat(bytes(earlier).decodeToString()).isEqualTo(before)
        assertThat(sharedNames()).containsExactly("Row.denz.json", "Row.denz.json")
    }

    @Test
    fun sharingAlsoRemovesTheFilesOlderThanADay() {
        add("old", "Old Row", NewExercise())
        add("new", "New Row", NewExercise())
        checkNotNull(share("old"))
        val folder = shareDirectory.listFiles().orEmpty().single()
        val dayOld = MasterDataFixture.NOW.minus(Duration.ofHours(24)).toEpochMilli()
        assertThat(folder.setLastModified(dayOld - 1_000)).isTrue()

        checkNotNull(share("new"))

        assertThat(sharedNames()).containsExactly("New Row.denz.json")
        assertThat(folder.exists()).isFalse()
    }

    private fun sharedNames() =
        shareDirectory
            .walk()
            .filter { it.isFile }
            .map { it.name }
            .toList()

    @Test
    fun nothingPersonalIsInTheFile() {
        runBlocking(Dispatchers.IO) {
            LocalUserRepository(data.database, data.clock, data.ids).setDisplayName("Aron")
        }
        data.useWeightUnit(WeightUnit.LB)
        data.usePbMinReps(7)
        val chest = exerciseId("chest_press")
        // Stands for logs, records and goals, which refer to the exercise and have no storage yet.
        data.references.exercises.value = setOf(chest)
        val personal =
            listOfNotNull(
                "Aron",
                "2026",
                chest,
                runBlocking(Dispatchers.IO) { data.database.userProfileDao().findLive() }?.id,
                data.preferencesRow()?.id,
                defaultId("chest"),
                equipmentId("barbell"),
            ) + data.storedOptions().map { it.id }

        val text = bytes(checkNotNull(share(chest))).decodeToString()

        for (value in personal) assertThat(text).doesNotContain(value)
        assertThat(keys(Json.parseToJsonElement(text)) - ALLOWED_KEYS).isEmpty()
        assertThat(PortableJson.decode(text.encodeToByteArray()).credit).isNull()
    }

    @Test
    fun anArchivedOrUnsupportedOrDeletedExerciseIsNotShared() {
        val chest = exerciseId("chest_press")
        val squat = exerciseId("back_squat")
        data.update(checkNotNull(data.exerciseRow(chest)).copy(archived = true))
        data.update(checkNotNull(data.exerciseRow(squat)).copy(trackingType = "telepathy"))
        data.deleteExercise(exerciseId("crunch"))

        assertThat(share(chest)).isNull()
        assertThat(share(squat)).isNull()
        assertThat(share(exerciseId("crunch"))).isNull()
        assertThat(share("no-such-exercise")).isNull()
        assertThat(shareDirectory.list().orEmpty().toList()).isEmpty()
    }

    @Test
    fun shareFilesOlderThanADayAreRemoved() {
        shareDirectory.mkdirs()
        val dayOld = MasterDataFixture.NOW.minus(Duration.ofHours(24)).toEpochMilli()
        val old = File(shareDirectory, "old.denz.json").apply { writeText("{}") }
        val recent = File(shareDirectory, "recent.denz.json").apply { writeText("{}") }
        assertThat(old.setLastModified(dayOld - 1_000)).isTrue()
        assertThat(recent.setLastModified(dayOld + 1_000)).isTrue()

        runBlocking(Dispatchers.IO) { data.shareFiles.removeOld() }

        assertThat(shareDirectory.list().orEmpty().toList()).containsExactly("recent.denz.json")
    }

    private fun keys(element: JsonElement): Set<String> =
        when (element) {
            is JsonObject -> element.keys + element.values.flatMap(::keys)
            is JsonArray -> element.flatMap(::keys).toSet()
            else -> emptySet()
        }

    private companion object {
        val ALLOWED_KEYS =
            setOf(
                "format",
                "schemaVersion",
                "root",
                "type",
                "ref",
                "defaultKey",
                "name",
                "recoverySeconds",
                "defaultConvention",
                "defaultIncrementKg",
                "showInName",
                "muscleGroups",
                "equipment",
                "variations",
                "exercises",
                "movement",
                "alsoKnownAs",
                "icon",
                "trackingType",
                "muscles",
                "cooldownSeconds",
                "options",
                "convention",
                "pbMinReps",
                "pbMinDistanceM",
            )
    }
}
