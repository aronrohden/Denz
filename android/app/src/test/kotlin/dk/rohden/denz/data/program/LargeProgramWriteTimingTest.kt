package dk.rohden.denz.data.program

import assertk.assertThat
import assertk.assertions.isLessThan
import assertk.assertions.isTrue
import dk.rohden.denz.testing.MasterDataFixture
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime

@RunWith(RobolectricTestRunner::class)
class LargeProgramWriteTimingTest {
    private val data = MasterDataFixture()

    @After
    fun close() = data.close()

    @Test
    fun aChangeOfOneFieldOfALargeProgramIsQuick() {
        data.insertProgramForFieldWrites()

        val times =
            List(9) { run ->
                val edit = weightEdit(run)
                measureTime { assertThat(runBlocking { data.planWriter.write("p", edit).await() }).isTrue() }
            }.sorted()

        println("Field write in the large program: ${times[4]}")
        assertThat(times[4]).isLessThan(250.milliseconds)
    }
}
