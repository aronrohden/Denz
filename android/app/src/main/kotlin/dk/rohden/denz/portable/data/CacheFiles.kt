package dk.rohden.denz.portable.data

import dk.rohden.denz.data.user.LocalFiles
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Duration
import javax.inject.Inject

private val MAX_AGE = Duration.ofHours(24)

/** Removes what was written to a cache folder more than a day ago. */
internal fun File.deleteOldFiles(clock: Clock) {
    val oldest = clock.millis() - MAX_AGE.toMillis()
    listFiles().orEmpty().filter { it.lastModified() < oldest }.forEach { it.deleteRecursively() }
}

/** Removes a cache folder, or throws, so that the caller tries again. */
internal fun File.deleteAll() {
    if (!deleteRecursively()) throw IOException("Cached files remain")
}

/** The shared and the opened files hold the user's data, so removing the local data takes them too. */
class PortableCaches
    @Inject
    constructor(
        private val shareFiles: ShareFileStore,
        private val imports: ImportCache,
    ) : LocalFiles {
        override suspend fun clear() {
            shareFiles.clear()
            imports.clear()
        }
    }
