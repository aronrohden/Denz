package dk.rohden.denz.portable.data

import assertk.assertThat
import assertk.assertions.containsAtLeast
import assertk.assertions.containsExactly
import assertk.assertions.doesNotContain
import assertk.assertions.each
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.data.sync.SyncRowStore
import dk.rohden.denz.data.sync.isPristine
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.testing.DEFAULT_COUNTS
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.optionId
import dk.rohden.denz.testing.StarterFixture
import dk.rohden.denz.testing.bundleFile
import dk.rohden.denz.testing.defaultBundle
import dk.rohden.denz.testing.starterBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

private val LINKING_WORDS = setOf("a", "an", "and", "of", "on", "the", "to", "with")

/** The bundle of an earlier version, without the exercise [slug]. */
private fun PortableFileV3.without(slug: String) =
    copy(exercises = exercises.filterNot { it.defaultKey == "exercise.$slug" })

@RunWith(RobolectricTestRunner::class)
class DefaultContentImporterTest {
    private val data = MasterDataFixture()

    @After
    fun close() = data.close()

    private fun done() = runBlocking { data.importer().firstImportDone.first() }

    private fun storedCounts() =
        mapOf(
            "muscle_group" to data.stored().size,
            "equipment" to data.storedEquipment().size,
            "variation" to data.storedVariations().size,
            "exercise" to data.storedExercises().size,
            "exercise_equipment_option" to data.storedOptions().size,
            "gym" to data.storedGyms().size,
        )

    private fun library() = data.library()

    private fun exercise(slug: String) = library().exercises.single { it.id == exerciseId(slug) }

    // The next app version adds Hip Thrust.
    private fun seedPrevious() = data.seed(defaultBundle { without("hip_thrust") })

    private fun seedUpdate() = data.seed(defaultBundle(version = DEFAULT_CONTENT_VERSION + 1))

    @Test
    fun theFirstLaunchAddsEveryDefaultItemInTheBackground() {
        assertThat(done()).isFalse()

        data.importer().start()
        data.awaitWrites()

        assertThat(storedCounts()).isEqualTo(DEFAULT_COUNTS)
        assertThat(done()).isTrue()
        val incline = checkNotNull(data.exerciseRow(exerciseId("incline_chest_press")))
        assertThat(incline.movement).isEqualTo("Chest Press")
        assertThat(incline.variation1Id).isEqualTo(MasterDataFixture.variationId("incline"))
        assertThat(incline.alsoKnownAs).isEqualTo("Bench Press")
        assertThat(incline.cooldownSeconds).isEqualTo(90.0)
        assertThat(incline.primaryMuscleId).isEqualTo(MasterDataFixture.defaultId("chest"))
        assertThat(incline.tertiaryMuscleId).isEqualTo(MasterDataFixture.defaultId("triceps"))
        assertThat(incline.defaultKey).isEqualTo("exercise.incline_chest_press")
        val assisted = checkNotNull(data.optionRow(optionId("pull_up", "machine", "assisted")))
        assertThat(assisted.exerciseId).isEqualTo(exerciseId("pull_up"))
        assertThat(assisted.equipmentId).isEqualTo(equipmentId("machine"))
        assertThat(assisted.position).isEqualTo(2)
        assertThat(assisted.defaultKey).isEqualTo("option.pull_up.machine.assisted")
    }

    @Test
    fun addedRowsHaveChangeTimeZeroAndAreNeverUploaded() {
        data.seed()

        data.storedExercises().forEach {
            assertThat(listOf(it.movementChangedAt, it.cooldownSecondsChangedAt, it.defaultKeyChangedAt))
                .each { time -> time.isEqualTo(Instant.EPOCH) }
            assertThat(it.createdAt).isEqualTo(MasterDataFixture.NOW)
            assertThat(it.localRevision).isEqualTo(1L)
        }
        val store = SyncRowStore(data.database)
        val registry = SyncRegistry()
        val rows =
            mapOf(
                "muscle_group" to data.stored().map { it.id },
                "equipment" to data.storedEquipment().map { it.id },
                "variation" to data.storedVariations().map { it.id },
                "exercise" to data.storedExercises().map { it.id },
                "exercise_equipment_option" to data.storedOptions().map { it.id },
            )
        runBlocking(Dispatchers.IO) {
            rows.forEach { (code, ids) ->
                val type = checkNotNull(registry.find(code))
                ids.forEach { assertThat(checkNotNull(store.find(type, it)).isPristine(type), name = code).isTrue() }
            }
        }
    }

    @Test
    fun theLibraryCoversEveryTrackingTypeAndConventionOfflineAndSignedOut() {
        data.seed()

        val exercises = library().exercises
        assertThat(exercises.map { it.trackingType }.toSet()).isEqualTo(TrackingType.Known.entries.toSet())
        assertThat(exercises.flatMap { it.options }.map { it.convention }.toSet())
            .isEqualTo(WeightConvention.Known.entries.toSet())
    }

    @Test
    fun defaultExercisesAreNamedConsistently() {
        data.seed()

        val names = library().exercises.flatMap { e -> e.options.map { it.name.full } + e.name.full }
        names.forEach { name ->
            val words = name.split(' ', '-').filterNot { it in LINKING_WORDS || it.startsWith("(") }
            assertThat(words.all { it.first().isUpperCase() }, name = name).isTrue()
        }
        assertThat(names).containsAtLeast("Barbell Back Squat", "Trap Bar Deadlift", "Dumbbell Concentration Curl")
        assertThat(exercise("chest_press").name.full).isEqualTo("Chest Press")
        assertThat(exercise("incline_chest_press").name.full).isEqualTo("Incline Chest Press")
        assertThat(exercise("chest_press").alternateNames).containsExactly("Bench Press")
        assertThat(exercise("incline_chest_press").alternateNames).containsExactly("Bench Press")
    }

    @Test
    fun aDeviceWithTheStarterSetKeepsItsItemsAndGetsTheMissingOnes() {
        data.seed(starterBundle())
        assertThat(data.storedExercises()).hasSize(StarterFixture.exercises.size)
        data.exerciseRepository.setCooldown(exerciseId("chest_press"), 180)
        data.awaitWrites()
        val squat = data.exerciseRow(exerciseId("back_squat"))

        seedUpdate()

        assertThat(storedCounts()).isEqualTo(DEFAULT_COUNTS)
        assertThat(data.storedExercises().map { it.id }.toSet()).hasSize(data.storedExercises().size)
        assertThat(data.exerciseRow(exerciseId("back_squat"))).isEqualTo(squat)
        assertThat(checkNotNull(data.exerciseRow(exerciseId("chest_press"))).cooldownSeconds).isEqualTo(180.0)
    }

    @Test
    fun anUpdateAddsOnlyTheNewExerciseOnce() {
        seedPrevious()
        val before = data.storedExercises()
        assertThat(data.exerciseRow(exerciseId("hip_thrust"))).isNull()

        repeat(2) { seedUpdate() }

        assertThat(data.exerciseRow(exerciseId("hip_thrust"))).isNotNull()
        assertThat(data.storedExercises()).hasSize(before.size + 1)
        assertThat(data.storedExercises().filterNot { it.id == exerciseId("hip_thrust") }).isEqualTo(before)
    }

    @Test
    fun anUpToDateStartReadsNoBundle() {
        data.seed()

        data.seed(DefaultBundle(DEFAULT_CONTENT_VERSION) { error("The bundle was read") })

        assertThat(storedCounts()).isEqualTo(DEFAULT_COUNTS)
    }

    @Test
    fun aDeletedDefaultStaysDeletedAfterARestartAndAnUpdate() {
        seedPrevious()
        data.deleteExercise(exerciseId("crunch"))

        data.seed()
        seedUpdate()

        assertThat(checkNotNull(data.exerciseRow(exerciseId("crunch"))).deletedAt).isEqualTo(MasterDataFixture.NOW)
        assertThat(library().exercises.map { it.id }).doesNotContain(exerciseId("crunch"))
        assertThat(data.storedOptions().map { it.exerciseId }).doesNotContain(exerciseId("crunch"))
    }

    @Test
    fun aDefaultInUseCannotBeDeleted() {
        data.seed()
        val id = exerciseId("chest_press")
        data.references.exercises.value = setOf(id)

        assertThat(runBlocking(Dispatchers.IO) { data.exerciseRepository.delete(id) }).isNull()

        assertThat(checkNotNull(data.exerciseRow(id)).deletedAt).isNull()
    }

    @Test
    fun aHiddenDefaultStaysHiddenAfterAnUpdate() {
        seedPrevious()
        data.exerciseRepository.setArchived(exerciseId("rowing"), true)
        data.awaitWrites()

        seedUpdate()

        assertThat(checkNotNull(data.exerciseRow(exerciseId("rowing"))).archived).isTrue()
        assertThat(exercise("rowing").archived).isTrue()
    }

    @Test
    fun anEditedDefaultKeepsTheUsersValuesAfterARestartAndAnUpdate() {
        seedPrevious()
        data.exerciseRepository.setCooldown(exerciseId("chest_press"), 180)
        data.repository.saveName(MasterDataFixture.defaultId("quads"), "Quadriceps", 72)
        data.awaitWrites()

        data.seed()
        seedUpdate()

        assertThat(checkNotNull(data.exerciseRow(exerciseId("chest_press"))).cooldownSeconds).isEqualTo(180.0)
        val quads = checkNotNull(data.row(MasterDataFixture.defaultId("quads")))
        assertThat(quads.name).isEqualTo("Quadriceps")
        assertThat(data.stored()).hasSize(DEFAULT_COUNTS.getValue("muscle_group"))
    }

    @Test
    fun aFailedImportWritesNothingAndTheNextStartTriesAgain() {
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER refuse BEFORE INSERT ON exercise_equipment_option BEGIN SELECT RAISE(ABORT, 'no'); END",
        )

        data.importer().start()
        data.awaitWrites()

        assertThat(storedCounts().values.toList().distinct()).containsExactly(0)
        assertThat(done()).isFalse()

        data.database.openHelper.writableDatabase
            .execSQL("DROP TRIGGER refuse")
        data.importer().start()
        data.awaitWrites()
        assertThat(storedCounts()).isEqualTo(DEFAULT_COUNTS)
    }

    @Test
    fun aBundleThatCannotBeReadWritesNothingAndDoesNotCrash() {
        data.importer(DefaultBundle(DEFAULT_CONTENT_VERSION) { "{".encodeToByteArray() }).start()
        data.awaitWrites()

        assertThat(data.stored()).isEmpty()
        assertThat(data.storedExercises()).isEmpty()
        assertThat(done()).isFalse()
    }

    @Test
    fun aLaterSuccessClearsTheFailure() {
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER refuse BEFORE INSERT ON exercise_equipment_option BEGIN SELECT RAISE(ABORT, 'no'); END",
        )
        val importer = data.importer()
        importer.start()
        data.awaitWrites()
        assertThat(importer.importFailed.value).isTrue()

        data.database.openHelper.writableDatabase
            .execSQL("DROP TRIGGER refuse")
        importer.start()
        data.awaitWrites()

        assertThat(importer.importFailed.value).isFalse()
        assertThat(storedCounts()).isEqualTo(DEFAULT_COUNTS)
    }

    @Test
    fun theKeysAreThoseOfTheBundle() =
        runBlocking {
            val keys = data.importer().keys()

            assertThat(keys.toList()).containsAtLeast("muscle.chest", "equipment.cable", "exercise.crunch")
            assertThat(keys).hasSize(
                with(bundleFile) { muscleGroups.size + equipment.size + variations.size + exercises.size },
            )
        }
}
