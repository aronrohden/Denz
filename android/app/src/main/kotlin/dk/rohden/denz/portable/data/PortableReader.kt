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
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.InputStream
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

private val READ_TIMEOUT = 10.seconds
private const val BUFFER_BYTES = 8 * 1_024

/** The unit types that can be imported as the root of a shared file. */
private val importableUnits = setOf(UnitType.EXERCISE)

sealed interface FileBytes {
    class Read(
        val bytes: ByteArray,
    ) : FileBytes

    data class Refused(
        val error: PortableError,
    ) : FileBytes
}

/** The one way a file from outside is read. */
class PortableReader
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
        @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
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
            val reading =
                scope.async(ioDispatcher) {
                    // Whatever another app's provider throws means that the file cannot be opened.
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use {
                            it.readAtMost(Limits.FILE_BYTES + 1) { ensureActive() }
                        }
                    }.getOrNull()
                }
            return try {
                withTimeoutOrNull(READ_TIMEOUT) { reading.await() }
            } finally {
                reading.cancel()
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
