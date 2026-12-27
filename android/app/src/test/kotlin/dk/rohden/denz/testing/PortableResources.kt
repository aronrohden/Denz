package dk.rohden.denz.testing

import dk.rohden.denz.domain.portable.PortableFileV2
import dk.rohden.denz.domain.portable.PortableJson
import dk.rohden.denz.domain.portable.ReadResult
import dk.rohden.denz.domain.portable.UnitType
import dk.rohden.denz.domain.portable.readPortableFile
import kotlinx.coroutines.runBlocking

/** Whether the checks of an import accept [file]. */
fun passesImportChecks(file: PortableFileV2): Boolean =
    runBlocking {
        readPortableFile(PortableJson.encode(file), setOf(UnitType.EXERCISE, UnitType.GYM))
    } is ReadResult.Accepted

/** The bytes of a committed file under `test/resources/portable`. */
fun portableResource(path: String): ByteArray =
    checkNotNull(Thread.currentThread().contextClassLoader?.getResourceAsStream("portable/$path")) { "No $path" }
        .use { it.readBytes() }
