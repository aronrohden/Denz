package dk.rohden.denz.data.program

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isTrue
import dk.rohden.denz.testing.MasterDataFixture
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A change of one field in the reference large program of 630 blocks and 3 780 sets. */
@RunWith(RobolectricTestRunner::class)
class LargeProgramWriteTest {
    private val queries = mutableListOf<String>()
    private val data = MasterDataFixture { synchronized(queries) { queries += it } }

    @After
    fun close() = data.close()

    @Test
    fun aChangeOfOneFieldReadsOnlyTheSetsOfItsBlock() {
        data.insertProgramForFieldWrites()
        synchronized(queries) { queries.clear() }

        repeat(9) { run ->
            assertThat(runBlocking { data.planWriter.write("p", weightEdit(run)).await() }).isTrue()
        }

        val wholeProgram =
            synchronized(queries) { queries.filter { "FROM program_set WHERE program_id" in it } }
        assertThat(wholeProgram).isEmpty()
    }
}
