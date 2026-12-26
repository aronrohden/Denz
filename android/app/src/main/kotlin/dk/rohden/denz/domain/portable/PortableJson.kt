package dk.rohden.denz.domain.portable

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

/** The one JSON configuration of Denz files. */
@OptIn(ExperimentalSerializationApi::class)
object PortableJson {
    private val strict =
        Json {
            prettyPrint = true
            prettyPrintIndent = "  "
            explicitNulls = false
        }

    fun encode(file: PortableFileV1): ByteArray = (strict.encodeToString(file) + "\n").encodeToByteArray()

    /** Throws on anything that is not exactly the format. */
    fun decode(bytes: ByteArray): PortableFileV1 =
        strict.decodeFromString(bytes.decodeToString(throwOnInvalidSequence = true))
}
