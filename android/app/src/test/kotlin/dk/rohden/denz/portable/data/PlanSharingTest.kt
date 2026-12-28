package dk.rohden.denz.portable.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.endsWith
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThanOrEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.domain.portable.Limits
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.portable.PortableJson
import dk.rohden.denz.domain.portable.RootV1
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.ShadowShareProvider
import dk.rohden.denz.testing.insertLargeProgram
import dk.rohden.denz.testing.insertSplit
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
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowShareProvider::class], instrumentedPackages = ["androidx.core.content"])
class PlanSharingTest {
    private val data = MasterDataFixture().apply { seed() }
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val startLocale = Locale.getDefault()

    @After
    fun close() {
        Locale.setDefault(startLocale)
        data.close()
    }

    private fun share(
        itemId: String,
        programId: String = "split",
    ): String = checkNotNull(runBlocking(Dispatchers.IO) { data.planSharing.share(programId, itemId) })

    private fun bytes(uri: String): ByteArray = ShadowShareProvider.bytes(context, uri)

    private fun shared(itemId: String): PortableFileV3 =
        PortableJson.decode(bytes(share(itemId))).also { assertThat(passesImportChecks(it)).isEqualTo(true) }

    private fun setDisplayName(name: String) =
        runBlocking(Dispatchers.IO) {
            LocalUserRepository(data.database, data.clock, data.ids).setDisplayName(name)
        }

    @Test
    fun theSamePlanGivesTheSameBytesInEveryRegionAndUnit() {
        data.insertSplit()
        setDisplayName("Aron")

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

            for ((item, golden) in listOf(
                "split" to "program",
                "base" to "routine",
                "push" to "session",
                "chest" to "exercise-block",
            )) {
                assertThat(bytes(share(item)).decodeToString(), name = "$golden $locale $weight $distance")
                    .isEqualTo(portableResource("v3/$golden.denz.json").decodeToString())
            }
        }
    }

    @Test
    fun aProgramIsSharedWithItsStructureItsExercisesAndTheDisplayNameAsCredit() {
        data.insertSplit()
        setDisplayName("Aron")

        val uri = share("split")
        val file = PortableJson.decode(bytes(uri))

        assertThat(uri).endsWith("My%20split.denz.json")
        assertThat(file.root).isEqualTo(RootV1("program", "p1"))
        assertThat(file.credit?.authorName).isEqualTo("Aron")
        assertThat(file.programs.single().name).isEqualTo("My split")
        assertThat(
            file.routines
                .single()
                .days
                .map { it.rest },
        ).containsExactly(false, true)
        assertThat(file.sessions.single().blocks).containsExactly("b1", "b2", "b3")
        // The archived exercise of the user's own is part of the plan too.
        assertThat(file.exercises.map { it.movement }).containsExactly("Chest Press", "Plank", "Cable Squeeze")
        assertThat(
            file.exerciseBlocks
                .first()
                .sets
                .map { it.reps },
        ).containsExactly(12, 8, 8)
    }

    @Test
    fun theStoredCreditGoesBeforeTheDisplayName() {
        data.insertSplit(creditName = "Alice")
        setDisplayName("Aron")

        assertThat(shared("split").credit?.authorName).isEqualTo("Alice")
    }

    @Test
    fun aProgramOfAUserWithoutADisplayNameHasNoCredit() {
        data.insertSplit()

        assertThat(shared("split").credit).isNull()
    }

    @Test
    fun onlyAProgramCarriesACredit() {
        data.insertSplit(creditName = "Alice")
        setDisplayName("Aron")

        for ((item, type) in listOf("base" to "routine", "push" to "session", "chest" to "exercise_block")) {
            val file = shared(item)

            assertThat(file.root?.type).isEqualTo(type)
            assertThat(file.credit, name = item).isNull()
            assertThat(file.programs).isEmpty()
        }
        val session = shared("push")
        assertThat(session.routines).isEmpty()
        assertThat(session.sessions.single().name).isEqualTo("Push")
        assertThat(
            session.exerciseBlocks.map { it.sets.size },
        ).containsExactly(3, 1, 1)
    }

    @Test
    fun aSharedFileHoldsNothingButThePlanAndWhatItUses() {
        data.insertSplit()
        setDisplayName("Aron")

        val keys = keysOf(Json.parseToJsonElement(bytes(share("split")).decodeToString()))
        val text = bytes(share("split")).decodeToString()

        assertThat(keys - ALLOWED_KEYS).isEmpty()
        for (private in listOf("monday", "sunday", "\"split\"", "\"base\"", "\"push\"", "warmup-", "2026-", "active")) {
            assertThat(text.contains(private), name = private).isEqualTo(false)
        }
        assertThat(
            keysOf(Json.parseToJsonElement(text)).filter { it == "id" || it.endsWith("At") || it.endsWith("Id") },
        ).containsExactlyInAnyOrder()
    }

    @Test
    fun theReferenceLargeProgramStaysWithinTheLimitsOfAFile() {
        data.addChestExercise("exercise", "Press")
        data.insertLargeProgram()

        val bytes = bytes(share("large", programId = "large"))
        val file = PortableJson.decode(bytes)

        assertThat(bytes.size).isLessThanOrEqualTo(Limits.FILE_BYTES)
        assertThat(file.exerciseBlocks.size).isEqualTo(3 * 7 * 3 * 10)
        assertThat(file.exerciseBlocks.sumOf { it.sets.size }).isEqualTo(3 * 7 * 3 * 10 * 6)
        assertThat(
            file.exerciseBlocks.size + file.sessions.size + file.routines.size + file.programs.size +
                file.exercises.size + file.equipment.size + file.muscleGroups.size,
        ).isLessThanOrEqualTo(Limits.ITEMS)
        assertThat(passesImportChecks(file)).isEqualTo(true)
    }

    private fun keysOf(element: JsonElement): Set<String> =
        when (element) {
            is JsonObject -> element.keys + element.values.flatMap(::keysOf)
            is JsonArray -> element.flatMapTo(mutableSetOf(), ::keysOf)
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
                "credit",
                "authorName",
                "muscleGroups",
                "equipment",
                "variations",
                "exercises",
                "exerciseBlocks",
                "programs",
                "routines",
                "sessions",
                "defaultKey",
                "name",
                "recoverySeconds",
                "defaultConvention",
                "defaultIncrementKg",
                "showInName",
                "movement",
                "alsoKnownAs",
                "icon",
                "trackingType",
                "muscles",
                "cooldownSeconds",
                "options",
                "convention",
                "pbMinReps",
                "exercise",
                "option",
                "notes",
                "sets",
                "kind",
                "reps",
                "weightKg",
                "durationSeconds",
                "phases",
                "length",
                "repeatCount",
                "gapDays",
                "days",
                "rest",
                "timeOfDayMinutes",
                "blocks",
            )
    }
}
