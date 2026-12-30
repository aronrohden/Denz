package dk.rohden.denz.data.program

import assertk.assertThat
import assertk.assertions.isLessThan
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.insertLargeProgram
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

@RunWith(RobolectricTestRunner::class)
class PlanHistoryTimingTest {
    private val data = MasterDataFixture()

    @After
    fun close() = data.close()

    // Design Performance: copy and delete of the large program take under 1 s on a device. The bound here is generous.
    @Test
    fun aLargeProgramIsCopiedAndDeletedWithinBounds() {
        data.insertLargeProgram()

        val copy = measureTime { runBlocking { checkNotNull(data.planWriter.copy("large").await()) } }
        val delete = measureTime { runBlocking { checkNotNull(data.planWriter.delete("large").await()) } }

        assertThat(copy).isLessThan(10.seconds)
        assertThat(delete).isLessThan(10.seconds)
    }
}
