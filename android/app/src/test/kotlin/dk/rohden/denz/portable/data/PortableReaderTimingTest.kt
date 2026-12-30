package dk.rohden.denz.portable.data

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.domain.portable.PortableError
import dk.rohden.denz.testing.portableReader
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.time.measureTimedValue

private const val URI = "content://files/shared.denz.json"

@RunWith(RobolectricTestRunner::class)
class PortableReaderTimingTest {
    @Test
    fun aFiftyMebibyteFileIsRefusedQuickly() {
        val reader = portableReader()
        openedFiftyMebibyteFile(URI)

        val (result, duration) = measureTimedValue { runBlocking { reader.read(URI) } }

        assertThat((result as FileBytes.Refused).error).isEqualTo(PortableError.TooLarge)
        assertThat(duration.inWholeMilliseconds).isLessThan(1_000L)
    }
}
