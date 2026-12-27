package dk.rohden.denz.portable.data

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isLessThan
import assertk.assertions.isLessThanOrEqualTo
import assertk.assertions.isTrue
import dk.rohden.denz.domain.portable.Limits
import dk.rohden.denz.domain.portable.PortableError
import dk.rohden.denz.domain.portable.ReadResult
import dk.rohden.denz.testing.StalledStream
import dk.rohden.denz.testing.openedFile
import dk.rohden.denz.testing.ownExerciseFile
import dk.rohden.denz.testing.portableReader
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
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

    @Test
    fun aReadThatIsGivenUpHasItsStreamClosed() =
        runTest {
            val stalled = StalledStream()
            openedFile(URI) { stalled }
            val result = async { reader.read(URI) }
            runCurrent()
            assertThat(stalled.reading.await(5, TimeUnit.SECONDS)).isTrue()

            assertThat((result.await() as FileBytes.Refused).error).isEqualTo(PortableError.CannotOpen)

            assertThat(stalled.closed.await(5, TimeUnit.SECONDS)).isTrue()
        }

    // Closing does not free these, as with a provider that hangs for good.
    @Test
    fun providersThatNeverAnswerHoldOnlyAFewThreads() =
        runTest {
            val release = CountDownLatch(1)
            val reading = AtomicInteger()
            openedFile(URI) {
                object : InputStream() {
                    override fun read(): Int {
                        reading.incrementAndGet()
                        release.await()
                        return -1
                    }
                }
            }

            val results = List(10) { async { reader.read(URI) } }.awaitAll()

            assertThat(reading.get()).isLessThanOrEqualTo(4)
            results.forEach { assertThat((it as FileBytes.Refused).error).isEqualTo(PortableError.CannotOpen) }
            release.countDown()
        }

    @Test
    fun onlyAUnitWithAHandlerIsImportable(): Unit =
        runBlocking {
            val file = ownExerciseFile()

            assertThat(reader.check(file)).isInstanceOf<ReadResult.Accepted>()
            assertThat(portableReader(units = setOf("muscle_group")).check(file)).isInstanceOf<ReadResult.Refused>()
        }
}
