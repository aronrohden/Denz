package dk.rohden.denz.data.masterdata

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.doesNotContain
import assertk.assertions.each
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.data.sync.SyncRowStore
import dk.rohden.denz.data.sync.isPristine
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

private val LINKING_WORDS = setOf("a", "an", "and", "of", "on", "the", "to", "with")

@RunWith(RobolectricTestRunner::class)
class ExerciseStarterTest {
    private val data = MasterDataFixture()
    private val starter = StarterSet()
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @After
    fun close() = data.close()

    private fun library() = runBlocking { data.exerciseRepository.observe().first() }

    private fun exercise(slug: String) = library().exercises.single { it.id == exerciseId(slug) }

    // The next app version, whose starter set has one exercise more.
    private fun update() =
        StarterSet(
            version = 2,
            muscleGroups = starter.muscleGroups,
            equipment = starter.equipment,
            variations = starter.variations,
            exercises =
                starter.exercises +
                    StarterExercise(
                        "new_item",
                        starter.exercises.first().movement,
                        TrackingType.Known.REPS,
                        emptyList(),
                        listOf("bodyweight" to WeightConvention.Known.BODYWEIGHT),
                    ),
        )

    @Test
    fun theStarterSetCoversEveryTrackingTypeAndConvention() {
        assertThat(starter.exercises.map { it.trackingType }.toSet()).isEqualTo(TrackingType.Known.entries.toSet())
        assertThat(
            starter.exercises
                .flatMap { it.options }
                .map { it.convention }
                .toSet(),
        ).isEqualTo(WeightConvention.Known.entries.toSet())
        assertThat(starter.exercises.mapNotNull { it.variation }).containsExactly("incline")
        assertThat(starter.exercises).hasSize(18)
        assertThat(starter.exercises.flatMap { it.options }).hasSize(40)
    }

    @Test
    fun everyReferenceResolvesToAStarterKeyAndKeysAreUnique() {
        val muscles = starter.muscleGroups.map { it.slug }.toSet()
        val equipment = starter.equipment.map { it.slug }.toSet()
        val variations = starter.variations.map { it.slug }.toSet()
        starter.exercises.forEach { exercise ->
            assertThat(exercise.muscles.all { it in muscles }, name = exercise.slug).isTrue()
            assertThat(exercise.equipment.all { it.first in equipment }, name = exercise.slug).isTrue()
            assertThat(exercise.variation == null || exercise.variation in variations, name = exercise.slug).isTrue()
            assertThat(exercise.muscles.toSet()).hasSize(exercise.muscles.size)
        }
        val keys = (starter.exercises + starter.exercises.flatMap { it.options }).map { it.defaultKey }
        assertThat(keys.toSet()).hasSize(keys.size)
        assertThat(keys.all { Regex("[a-z0-9_.]{1,100}").matches(it) }).isTrue()
        assertThat(
            starter.exercises
                .first { it.slug == "pull_up" }
                .options[1]
                .defaultKey,
        ).isEqualTo("option.pull_up.bodyweight.weighted")
    }

    @Test
    fun noStarterMovementStartsWithAVariationOrEquipmentName() {
        val others =
            (starter.variations.map { it.name } + starter.equipment.map { it.name }).map { context.getString(it) }
        starter.exercises.map { context.getString(it.movement) }.forEach { movement ->
            assertThat(others.filter { "$movement ".startsWith("$it ", ignoreCase = true) }, name = movement).isEmpty()
        }
    }

    @Test
    fun theFirstLaunchStoresTheExercisesAndTheirOptions() {
        data.seed()

        assertThat(data.storedExercises()).hasSize(18)
        assertThat(data.storedOptions()).hasSize(40)
        val inclined = checkNotNull(data.exerciseRow(exerciseId("incline_chest_press")))
        assertThat(inclined.movement).isEqualTo("Chest Press")
        assertThat(inclined.variation1Id).isEqualTo(MasterDataFixture.variationId("incline"))
        assertThat(inclined.alsoKnownAs).isEqualTo("Bench Press")
        assertThat(inclined.cooldownSeconds).isEqualTo(90.0)
        assertThat(inclined.trackingType).isEqualTo("reps_weight")
        assertThat(inclined.primaryMuscleId).isEqualTo(MasterDataFixture.defaultId("chest"))
        assertThat(inclined.tertiaryMuscleId).isEqualTo(MasterDataFixture.defaultId("triceps"))
        val optionId = DefaultIds.of("exercise_equipment_option", "option.pull_up.machine.assisted")
        val option = checkNotNull(data.optionRow(optionId))
        assertThat(option.exerciseId).isEqualTo(exerciseId("pull_up"))
        assertThat(option.position).isEqualTo(2)
        assertThat(option.convention).isEqualTo("assisted")
        assertThat(option.pbMinReps).isNull()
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
    fun chestPressAndInclineChestPressAreSeparateAndBenchPressIsOnlyAnAlternateName() {
        data.seed()

        val chest = exercise("chest_press")
        val incline = exercise("incline_chest_press")
        assertThat(listOf(chest.name.full, incline.name.full)).containsExactly("Chest Press", "Incline Chest Press")
        assertThat(chest.alternateNames).containsExactly("Bench Press")
        assertThat(incline.alternateNames).containsExactly("Bench Press")
        assertThat(library().exercises.map { it.movement }).doesNotContain("Bench Press")
    }

    @Test
    fun everyStarterNameIsInTitleCase() {
        data.seed()

        val names =
            library().exercises.flatMap { exercise ->
                exercise.options.map { it.name.full } + exercise.name.full
            }
        assertThat(names).hasSize(58)
        names.forEach { name ->
            val words = name.split(' ', '-').filterNot { it in LINKING_WORDS || it.startsWith("(") }
            assertThat(words.all { it.first().isUpperCase() }, name = name).isTrue()
        }
        assertThat(
            exercise("back_squat")
                .options
                .first()
                .name.full,
        ).isEqualTo("Barbell Back Squat")
        assertThat(
            exercise("deadlift")
                .options
                .last()
                .name.full,
        ).isEqualTo("Trap Bar Deadlift")
    }

    @Test
    fun seededRowsHaveChangeTimeZeroAndAreNeverUploaded() {
        data.seed()

        data.storedExercises().forEach {
            assertThat(listOf(it.movementChangedAt, it.cooldownSecondsChangedAt, it.defaultKeyChangedAt))
                .each { time -> time.isEqualTo(Instant.EPOCH) }
            assertThat(it.localRevision).isEqualTo(1L)
        }
        val store = SyncRowStore(data.database)
        val registry = SyncRegistry()
        listOf(
            "exercise" to exerciseId("crunch"),
            "exercise_equipment_option" to
                DefaultIds.of("exercise_equipment_option", "option.crunch.bodyweight.bodyweight"),
        ).forEach { (code, id) ->
            val type = checkNotNull(registry.find(code))
            assertThat(checkNotNull(store.find(type, id)).isPristine(type), name = code).isTrue()
        }
    }

    @Test
    fun restartingAndUpdatingKeepEachStarterExerciseExactlyOnce() {
        repeat(3) { data.seed() }
        assertThat(data.storedExercises()).hasSize(18)
        assertThat(data.storedOptions()).hasSize(40)

        data.seed(update())

        assertThat(data.storedExercises()).hasSize(19)
        assertThat(data.storedOptions()).hasSize(41)
        assertThat(data.exerciseRow(exerciseId("new_item"))).isNotNull()
    }

    @Test
    fun aDeletedCrunchStaysDeletedAfterARestartAndAnUpdate() {
        data.seed()
        data.deleteExercise(exerciseId("crunch"))

        data.seed()
        data.seed(update())

        assertThat(checkNotNull(data.exerciseRow(exerciseId("crunch"))).deletedAt).isEqualTo(MasterDataFixture.NOW)
        assertThat(library().exercises.map { it.id }).doesNotContain(exerciseId("crunch"))
        assertThat(data.storedOptions().map { it.exerciseId }).doesNotContain(exerciseId("crunch"))
    }

    @Test
    fun anEditedCooldownIsKeptAfterARestartAndAnUpdate() {
        data.seed()
        data.update(
            checkNotNull(data.exerciseRow(exerciseId("chest_press")))
                .copy(cooldownSeconds = 180.0, cooldownSecondsChangedAt = MasterDataFixture.NOW, localRevision = 2),
        )

        data.seed()
        data.seed(update())

        assertThat(checkNotNull(data.exerciseRow(exerciseId("chest_press"))).cooldownSeconds).isEqualTo(180.0)
        assertThat(data.storedExercises().filter { it.id == exerciseId("chest_press") }.map { it.cooldownSeconds })
            .containsExactlyInAnyOrder(180.0)
    }
}
