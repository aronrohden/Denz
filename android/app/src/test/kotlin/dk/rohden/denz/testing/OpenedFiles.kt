package dk.rohden.denz.testing

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.portable.data.ImportCache
import dk.rohden.denz.portable.data.PortableReader
import dk.rohden.denz.portable.data.UnitHandler
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.InputStream
import java.time.Clock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Provider

private val context: Context get() = ApplicationProvider.getApplicationContext()

/** Makes [uri] a file of another app. */
fun openedFile(
    uri: String,
    content: () -> InputStream,
) = shadowOf(context.contentResolver).registerInputStreamSupplier(Uri.parse(uri), content)

fun openedFile(
    uri: String,
    bytes: ByteArray,
) = openedFile(uri) { bytes.inputStream() }

/** A provider that answers only once [release] is called, or the stream is closed. */
class StalledStream : InputStream() {
    private val released = CountDownLatch(1)

    /** Counted down once a read waits. */
    val reading = CountDownLatch(1)

    /** Counted down once the stream is closed. */
    val closed = CountDownLatch(1)

    fun release() = released.countDown()

    override fun read(): Int {
        reading.countDown()
        released.await()
        return -1
    }

    override fun close() {
        closed.countDown()
        release()
    }
}

fun portableReader(
    io: CoroutineDispatcher = Dispatchers.IO,
    default: CoroutineDispatcher = Dispatchers.Default,
    units: Set<String> = setOf("exercise", "gym", "exercise_block", "session", "routine", "program"),
) = PortableReader(
    context,
    io,
    default,
    CoroutineScope(SupervisorJob()),
    units.associateWith { Provider<UnitHandler> { error("Only the codes are read") } },
)

fun importCache(
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    clock: Clock = Clock.systemUTC(),
): ImportCache {
    val ids = AtomicInteger()
    return ImportCache(
        context,
        IdGenerator { "cached-${ids.incrementAndGet()}" },
        clock,
        dispatcher,
        CoroutineScope(SupervisorJob() + dispatcher),
    )
}

/** The files the app keeps for imports. */
fun cachedImports(): List<File> = File(context.cacheDir, "import").listFiles().orEmpty().toList()
