package dk.rohden.denz.portable.data

import assertk.assertThat
import assertk.assertions.isInstanceOf
import assertk.assertions.isLessThan
import dk.rohden.denz.testing.MasterDataFixture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

@RunWith(RobolectricTestRunner::class)
class LargePlanImportTimingTest {
    private val data = MasterDataFixture().apply { seed() }

    @After
    fun close() = data.close()

    @Test
    fun aLargeProgramIsSavedInGoodTime() {
        val plan = data.planLargeProgram()

        val (result, time) = measureTimedValue { runBlocking(Dispatchers.IO) { data.importing.writer.write(plan) } }

        println("Import of 630 blocks: $time")
        assertThat(result).isInstanceOf<ImportResult.Saved>()
        assertThat(time).isLessThan(30.seconds)
    }
}
