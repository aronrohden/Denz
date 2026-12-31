package dk.rohden.denz.data.workout

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.testing.MasterDataFixture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MachineNoteRepositoryTest {
    @get:Rule
    val data = MasterDataFixture()

    private val repository by lazy { MachineNoteRepository(data.database, data.queue, data.clock) }

    private fun write(
        text: String,
        gymId: String = "central",
    ) {
        repository.write("leg-press", gymId, text)
        data.awaitWrites()
    }

    private fun shown(gymId: String = "central") =
        runBlocking(Dispatchers.IO) { repository.observe(gymId, setOf("leg-press", "squat")).first() }

    private fun row(gymId: String = "central") =
        runBlocking(Dispatchers.IO) {
            data.database
                .machineNoteDao()
                .findIncludingDeleted(DefaultIds.derived("machine_setting_note", "leg-press", gymId))
        }

    @Test
    fun aNoteIsKeptPerExerciseAndGymUnderAnIdDerivedFromBoth() {
        write("seat 4")

        assertThat(shown()).isEqualTo(mapOf("leg-press" to "seat 4"))
        assertThat(shown("home")).isEmpty()
        assertThat(row()).isNotNull()
        assertThat(row()?.gymId).isEqualTo("central")

        write("seat 2", "home")

        assertThat(shown("home")).isEqualTo(mapOf("leg-press" to "seat 2"))
        assertThat(shown()).isEqualTo(mapOf("leg-press" to "seat 4"))
    }

    @Test
    fun aChangeWritesTheSameRowAndTheSameTextChangesNothing() {
        write("seat 4")
        val first = checkNotNull(row())

        write("seat 4")

        assertThat(row()).isEqualTo(first)

        write("seat 5")

        assertThat(row()?.text).isEqualTo("seat 5")
        assertThat(row()?.localRevision).isEqualTo(first.localRevision + 1)
    }

    @Test
    fun anEmptyTextShowsNoNoteAndStartsNoRow() {
        write("")

        assertThat(row()).isNull()

        write("seat 4")
        write("")

        assertThat(shown()).isEmpty()
        assertThat(row()?.text).isEqualTo("")
    }

    @Test
    fun anInvalidTextIsNotStored() {
        write("x".repeat(201))

        assertThat(row()).isNull()
    }
}
