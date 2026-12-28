package dk.rohden.denz.testing

import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.portable.PortableJson
import dk.rohden.denz.domain.portable.ReadResult
import dk.rohden.denz.domain.portable.UnitType
import dk.rohden.denz.domain.portable.readPortableFile
import kotlinx.coroutines.runBlocking

/** Whether the checks of an import accept [file]. */
fun passesImportChecks(file: PortableFileV3): Boolean =
    runBlocking {
        readPortableFile(PortableJson.encode(file), UnitType.entries.toSet())
    } is ReadResult.Accepted

/** The bytes of a committed file under `test/resources/portable`. */
fun portableResource(path: String): ByteArray =
    checkNotNull(Thread.currentThread().contextClassLoader?.getResourceAsStream("portable/$path")) { "No $path" }
        .use { it.readBytes() }
