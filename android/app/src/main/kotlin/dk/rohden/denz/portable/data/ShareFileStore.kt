package dk.rohden.denz.portable.data

import android.content.Context
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.di.ApplicationScope
import dk.rohden.denz.di.IoDispatcher
import dk.rohden.denz.domain.portable.shareFileName
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.io.path.createTempDirectory

// The one folder the file provider exposes (res/xml/share_paths.xml).
private const val SHARE_DIRECTORY = "share"

/** The files that are handed to other apps. */
@Singleton
class ShareFileStore
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val clock: Clock,
        @IoDispatcher private val dispatcher: CoroutineDispatcher,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        /** Removes old files in the background, at app start. */
        fun start() {
            scope.launch { removeOld() }
        }

        suspend fun removeOld() = withContext(dispatcher) { directory().deleteOldFiles(clock) }

        /** Removes every shared file. */
        suspend fun clear() = withContext(dispatcher) { directory().deleteAll() }

        /** The `content` URI of a file called after [name], readable by whoever is granted it. */
        suspend fun write(
            name: String,
            bytes: ByteArray,
            fallbackName: String? = null,
        ): String =
            withContext(dispatcher) {
                directory().deleteOldFiles(clock)
                // A folder of its own, so that a later share never changes a file that an app may still be reading.
                val folder = createTempDirectory(directory().apply { mkdirs() }.toPath()).toFile()
                val fileName = fallbackName?.let { shareFileName(name, it) } ?: shareFileName(name)
                val file = File(folder, fileName)
                file.writeBytes(bytes)
                FileProvider.getUriForFile(context, "${context.packageName}.share", file).toString()
            }

        private fun directory() = File(context.cacheDir, SHARE_DIRECTORY)
    }
