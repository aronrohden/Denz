package dk.rohden.denz.data.masterdata

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExerciseByIdsTest {
    @get:Rule
    val data = MasterDataFixture()

    @Test
    fun anArchivedExerciseAndItsArchivedOptionCanStillBeNamed() {
        data.seed()
        data.addChestExercise("press", "Bench press")
        data.addChestExercise("fly", "Chest fly", equipment = "dumbbell")
        data.update(checkNotNull(data.exerciseRow("press")).copy(archived = true, updatedAt = NOW))
        val option = data.storedOptions().single { it.id == "press-option" }
        data.update(option.copy(archived = true))

        val found = runBlocking { data.exerciseRepository.observeByIds(setOf("press", "gone")).first() }

        assertThat(found.map { it.id }).containsExactly("press")
        assertThat(found.single().options.map { it.id }).containsExactly("press-option")
        assertThat(
            found
                .single()
                .options
                .single()
                .name.full,
        ).isEqualTo("Barbell Bench press")
    }
}
