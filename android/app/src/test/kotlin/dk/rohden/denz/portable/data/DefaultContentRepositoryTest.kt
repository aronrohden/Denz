package dk.rohden.denz.portable.data

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.variationId
import dk.rohden.denz.testing.starterBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class DefaultContentRepositoryTest {
    private val data = MasterDataFixture()
    private val defaults = data.defaultContent

    @After
    fun close() = data.close()

    private fun restore() = runBlocking(Dispatchers.IO) { defaults.restore() }

    private fun visibility() = runBlocking(Dispatchers.IO) { defaults.observeVisibility().first() }

    private fun choosable() =
        runBlocking(Dispatchers.IO) {
            data.exerciseRepository
                .observeChoosable()
                .first()
                .exercises
        }

    private fun hideDefaultExercises() {
        defaults.setShowDefaultExercises(false)
        data.awaitWrites()
    }

    private fun addCustom() {
        data.exerciseRepository.saveMovement("landmine", "Landmine Press", NewExercise())
        data.awaitWrites()
    }

    private fun archiveExercise(id: String) {
        data.exerciseRepository.setArchived(id, true)
        data.awaitWrites()
    }

    private fun everything() =
        listOf(
            data.stored().toSet(),
            data.storedEquipment().toSet(),
            data.storedVariations().toSet(),
            data.storedExercises().toSet(),
            data.storedOptions().toSet(),
            data.preferencesRow(),
        )

    @Test
    fun hiddenDefaultExercisesAreNotOfferedButStillResolveById() {
        data.seed()
        addCustom()
        val all = choosable().size

        hideDefaultExercises()

        assertThat(choosable().map { it.id }).isEqualTo(listOf("landmine"))
        val chest = data.library().exercises.single { it.id == exerciseId("chest_press") }
        assertThat(chest.name.full).isEqualTo("Chest Press")
        assertThat(chest.options.isNotEmpty()).isTrue()

        defaults.setShowDefaultExercises(true)
        data.awaitWrites()

        assertThat(choosable().size).isEqualTo(all)
    }

    @Test
    fun restoreShowsHiddenDefaultsAgainAndKeepsEdits() {
        data.seed()
        addCustom()
        archiveExercise("landmine")
        archiveExercise(exerciseId("rowing"))
        data.repository.items.setArchived(defaultId("neck"), true)
        data.equipmentRepository.items.setArchived(equipmentId("smith_machine"), true)
        data.variationRepository.items.setArchived(variationId("paused"), true)
        data.exerciseRepository.saveMovement(exerciseId("plank"), "Front Plank", NewExercise())
        data.awaitWrites()
        hideDefaultExercises()
        defaults.setShowDefaultPrograms(false)
        data.awaitWrites()
        val exercises = data.storedExercises().size

        assertThat(restore()).isNotNull()

        assertThat(data.exerciseRow(exerciseId("rowing"))?.archived).isEqualTo(false)
        assertThat(data.row(defaultId("neck"))?.archived).isEqualTo(false)
        assertThat(data.equipmentRow(equipmentId("smith_machine"))?.archived).isEqualTo(false)
        assertThat(data.variationRow(variationId("paused"))?.archived).isEqualTo(false)
        assertThat(data.exerciseRow("landmine")?.archived).isEqualTo(true)
        assertThat(visibility()).isEqualTo(DefaultVisibility(exercises = true, programs = true))
        assertThat(data.exerciseRow(exerciseId("plank"))?.movement).isEqualTo("Front Plank")
        assertThat(data.storedExercises().count { it.defaultKey == "exercise.plank" }).isEqualTo(1)
        assertThat(data.storedExercises().size).isEqualTo(exercises)
    }

    @Test
    fun restoreAddsDefaultsThatWereNeverAdded() {
        data.seed(starterBundle())
        val before = data.storedExercises().size

        assertThat(restore()).isNotNull()

        assertThat(data.storedExercises().size > before).isTrue()
        val added = checkNotNull(data.exerciseRow(exerciseId("rowing")))
        assertThat(added.defaultKey).isEqualTo("exercise.rowing")
        assertThat(added.movementChangedAt).isEqualTo(Instant.EPOCH)
    }

    @Test
    fun restoreNeverBringsBackADeletedDefault() {
        data.seed()
        data.deleteExercise(exerciseId("crunch"))
        val tombstone = data.exerciseRow(exerciseId("crunch"))

        assertThat(restore()).isNotNull()

        assertThat(data.exerciseRow(exerciseId("crunch"))).isEqualTo(tombstone)
        assertThat(tombstone?.deletedAt).isNotNull()
        assertThat(data.storedExercises().filter { it.movement == "Crunch" }).isEmpty()
        assertThat(data.storedOptions().filter { it.exerciseId == exerciseId("crunch") }).isEmpty()
    }

    @Test
    fun undoHidesAgainWhatWasUnhiddenAndPutsTheSettingsBack() {
        data.seed()
        archiveExercise(exerciseId("rowing"))
        hideDefaultExercises()
        val restored = checkNotNull(restore())

        defaults.undo(restored)
        data.awaitWrites()

        assertThat(data.exerciseRow(exerciseId("rowing"))?.archived).isEqualTo(true)
        assertThat(data.exerciseRow(exerciseId("plank"))?.archived).isEqualTo(false)
        assertThat(data.exerciseRow(exerciseId("rowing"))?.deletedAt).isNull()
        assertThat(visibility()).isEqualTo(DefaultVisibility(exercises = false, programs = true))
    }

    @Test
    fun aRestoreThatStorageRejectsChangesNothing() {
        data.seed()
        archiveExercise(exerciseId("rowing"))
        hideDefaultExercises()
        val before = everything()
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER refuse BEFORE UPDATE ON user_preferences BEGIN SELECT RAISE(ABORT, 'no'); END",
        )

        assertThat(restore()).isNull()

        assertThat(everything()).isEqualTo(before)
        assertThat(data.exerciseRow(exerciseId("rowing"))?.archived).isEqualTo(true)
        assertThat(visibility().exercises).isFalse()
    }
}
