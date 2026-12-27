package dk.rohden.denz.portable.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

private const val IMPORT_DIRECTORY = "import"

// The form of the names that write() gives. A name can come back from saved state, so no other is used.
private val cacheName = Regex("""[A-Za-z0-9-]+\.json""")

/** The read bytes of opened files, so that an import can be shown again without the permission to read its source. */
@Singleton
class ImportCache
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val ids: IdGenerator,
        private val clock: Clock,
        @IoDispatcher private val dispatcher: CoroutineDispatcher,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        /** Removes old files in the background, at app start. */
        fun start() {
            scope.launch { removeOld() }
        }

        suspend fun removeOld() = withContext(dispatcher) { directory().deleteOldFiles(clock) }

        /** The name under which [bytes] are kept, or null when they cannot be written. */
        suspend fun write(bytes: ByteArray): String? =
            withContext(dispatcher) {
                val name = "${ids.newId()}.json"
                directory().deleteOldFiles(clock)
                try {
                    File(directory().apply { mkdirs() }, name).writeBytes(bytes)
                    name
                } catch (_: IOException) {
                    null
                }
            }

        suspend fun read(name: String): ByteArray? =
            withContext(dispatcher) { file(name)?.takeIf { it.isFile }?.readBytes() }

        /** In the background, so that it also happens when the screen that asks for it is gone. */
        fun delete(name: String) {
            scope.launch(dispatcher) { file(name)?.delete() }
        }

        /** Removes every kept file. */
        suspend fun clear() = withContext(dispatcher) { directory().deleteAll() }

        private fun directory() = File(context.cacheDir, IMPORT_DIRECTORY)

        private fun file(name: String) = name.takeIf(cacheName::matches)?.let { File(directory(), it) }
    }
