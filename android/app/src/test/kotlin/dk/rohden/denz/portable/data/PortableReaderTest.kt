package dk.rohden.denz.portable.data

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import assertk.assertions.isLessThanOrEqualTo
import dk.rohden.denz.domain.portable.Limits
import dk.rohden.denz.domain.portable.PortableError
import dk.rohden.denz.testing.StalledStream
import dk.rohden.denz.testing.openedFile
import dk.rohden.denz.testing.portableReader
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.InputStream
import kotlin.time.measureTimedValue

private const val URI = "content://files/shared.denz.json"
private const val FIFTY_MEBIBYTES = 50 * 1_048_576

@RunWith(RobolectricTestRunner::class)
class PortableReaderTest {
    private val reader = portableReader()

    private fun read(source: String?) = runBlocking { reader.read(source) }

    private fun errorOf(source: String?) = (read(source) as FileBytes.Refused).error

    @Test
    fun theBytesOfAContentFileAreRead() {
        openedFile(URI, "{}".encodeToByteArray())

        assertThat((read(URI) as FileBytes.Read).bytes.decodeToString()).isEqualTo("{}")
    }

    @Test
    fun onlyAContentUriIsOpened() {
        val sources =
            listOf(null, "", "file:///data/data/dk.rohden.denz/databases/denz.db", "https://example.com/a.json")

        for (source in sources) assertThat(errorOf(source), name = "$source").isEqualTo(PortableError.CannotOpen)
    }

    @Test
    fun aFileThatCannotBeOpenedIsSaidToBeSo() {
        openedFile(URI) { throw SecurityException("no grant") }

        assertThat(errorOf(URI)).isEqualTo(PortableError.CannotOpen)
    }

    @Test
    fun readingOfAFiftyMebibyteFileStopsAtTheLimit() {
        var served = 0
        openedFile(URI) {
            object : InputStream() {
                override fun read(): Int = if (served++ < FIFTY_MEBIBYTES) ' '.code else -1

                override fun read(
                    buffer: ByteArray,
                    offset: Int,
                    length: Int,
                ): Int {
                    val count = minOf(length, FIFTY_MEBIBYTES - served)
                    served += count
                    return if (count == 0) -1 else count
                }
            }
        }

        val (error, duration) = measureTimedValue { errorOf(URI) }

        assertThat(error).isEqualTo(PortableError.TooLarge)
        assertThat(served).isLessThanOrEqualTo(Limits.FILE_BYTES + 1)
        assertThat(duration.inWholeMilliseconds).isLessThan(1_000L)
    }

    // The test clock runs the read timeout out at once, while the provider still has not answered.
    @Test
    fun aProviderThatNeverAnswersIsGivenUp() =
        runTest {
            val stalled = StalledStream()
            openedFile(URI) { stalled }

            val result = reader.read(URI)

            assertThat((result as FileBytes.Refused).error).isEqualTo(PortableError.CannotOpen)
            stalled.release()
        }
}
