package dk.rohden.denz.portable.data

import java.io.File
import java.time.Clock
import java.time.Duration

private val MAX_AGE = Duration.ofHours(24)

/** Removes the files of a cache folder that were written more than a day ago. */
internal fun File.deleteOldFiles(clock: Clock) {
    val oldest = clock.millis() - MAX_AGE.toMillis()
    listFiles().orEmpty().filter { it.lastModified() < oldest }.forEach { it.delete() }
}
