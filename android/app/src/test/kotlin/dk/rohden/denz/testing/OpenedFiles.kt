package dk.rohden.denz.testing

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.portable.data.ImportCache
import dk.rohden.denz.portable.data.PortableReader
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

/** A provider that answers only once [release] is called. */
class StalledStream : InputStream() {
    private val released = CountDownLatch(1)

    fun release() = released.countDown()

    override fun read(): Int {
        released.await()
        return -1
    }
}

fun portableReader(
    io: CoroutineDispatcher = Dispatchers.IO,
    default: CoroutineDispatcher = Dispatchers.Default,
) = PortableReader(context, io, default, CoroutineScope(SupervisorJob()))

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
