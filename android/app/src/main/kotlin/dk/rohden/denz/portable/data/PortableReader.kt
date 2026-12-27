package dk.rohden.denz.portable.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.di.IoDispatcher
import dk.rohden.denz.domain.portable.Limits
import dk.rohden.denz.domain.portable.PortableError
import dk.rohden.denz.domain.portable.ReadResult
import dk.rohden.denz.domain.portable.UnitType
import dk.rohden.denz.domain.portable.readPortableFile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds

private val READ_TIMEOUT = 10.seconds
private const val BUFFER_BYTES = 8 * 1_024

// A provider that never answers holds its thread, so reads get a few threads of their own.
private const val PARALLEL_READS = 4

sealed interface FileBytes {
    class Read(
        val bytes: ByteArray,
    ) : FileBytes

    data class Refused(
        val error: PortableError,
    ) : FileBytes
}

/** The one way a file from outside is read. */
@Singleton
class PortableReader
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
        @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
        @ApplicationScope private val scope: CoroutineScope,
        // Providers, so that only the codes are read and no handler is built.
        handlers: Map<String, @JvmSuppressWildcards Provider<UnitHandler>>,
    ) {
        /** The unit types that have a handler, which are those that can be the root of an imported file. */
        private val importableUnits = handlers.keys.mapNotNull(UnitType::fromCode).toSet()

        private val readDispatcher = ioDispatcher.limitedParallelism(PARALLEL_READS)

        /** The bytes behind the `content` URI [source], never more than a file may hold. */
        suspend fun read(source: String?): FileBytes {
            val uri = source?.toUri()
            if (uri?.scheme != ContentResolver.SCHEME_CONTENT) return FileBytes.Refused(PortableError.CannotOpen)
            val bytes = bytesOf(uri)
            return when {
                bytes == null -> FileBytes.Refused(PortableError.CannotOpen)
                bytes.size > Limits.FILE_BYTES -> FileBytes.Refused(PortableError.TooLarge)
                else -> FileBytes.Read(bytes)
            }
        }

        suspend fun check(bytes: ByteArray): ReadResult =
            withContext(defaultDispatcher) { readPortableFile(bytes, importableUnits) }

        // Not a child of the caller, so that a provider that never answers cannot hold the caller back.
        private suspend fun bytesOf(uri: Uri): ByteArray? {
            val opened = AtomicReference<InputStream>()
            val reading =
                scope.async(readDispatcher) {
                    // Whatever another app's provider throws means that the file cannot be opened.
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use {
                            opened.set(it)
                            ensureActive()
                            it.readAtMost(Limits.FILE_BYTES + 1) { ensureActive() }
                        }
                    }.getOrNull()
                }
            return try {
                withTimeoutOrNull(READ_TIMEOUT) { reading.await() }
            } finally {
                if (!reading.isCompleted) giveUp(reading, opened)
            }
        }

        // Closing the stream ends a read that waits for the provider. Not on a read thread, which may all be waiting.
        private fun giveUp(
            reading: Job,
            opened: AtomicReference<InputStream>,
        ) {
            reading.cancel()
            opened.get()?.let { stream -> scope.launch(ioDispatcher) { closeIgnoringFailure(stream) } }
        }

        private fun closeIgnoringFailure(stream: InputStream) {
            try {
                stream.close()
            } catch (ignored: IOException) {
                // The read was given up, so there is nobody left to tell.
            }
        }

        private fun InputStream.readAtMost(
            limit: Int,
            checkCancelled: () -> Unit,
        ): ByteArray {
            val read = ByteArrayOutputStream()
            val buffer = ByteArray(BUFFER_BYTES)
            while (read.size() < limit) {
                checkCancelled()
                val count = read(buffer, 0, minOf(buffer.size, limit - read.size()))
                if (count < 0) break
                read.write(buffer, 0, count)
            }
            return read.toByteArray()
        }
    }
