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
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton

// The one folder the file provider exposes (res/xml/share_paths.xml).
private const val SHARE_DIRECTORY = "share"
private val MAX_AGE = Duration.ofHours(24)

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

        suspend fun removeOld() =
            withContext(dispatcher) {
                val oldest = clock.millis() - MAX_AGE.toMillis()
                directory()
                    .listFiles()
                    .orEmpty()
                    .filter { it.lastModified() < oldest }
                    .forEach { it.delete() }
            }

        /** The `content` URI of a file called after [name], readable by whoever is granted it. */
        suspend fun write(
            name: String,
            bytes: ByteArray,
        ): String =
            withContext(dispatcher) {
                val file = File(directory().apply { mkdirs() }, shareFileName(name))
                file.writeBytes(bytes)
                FileProvider.getUriForFile(context, "${context.packageName}.share", file).toString()
            }

        private fun directory() = File(context.cacheDir, SHARE_DIRECTORY)
    }
