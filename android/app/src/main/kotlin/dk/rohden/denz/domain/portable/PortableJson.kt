package dk.rohden.denz.domain.portable

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/** What a file says it is, read before the rest of it. A value that is missing or of another type is null. */
data class Probe(
    val format: String?,
    val schemaVersion: Long?,
    val rootType: String?,
)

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
    fun decode(bytes: ByteArray): PortableFileV1 = decode(bytes, PortableFileV1.serializer())

    /** [decode] for the file of another version. */
    fun <T> decode(
        bytes: ByteArray,
        serializer: KSerializer<T>,
    ): T {
        val text = bytes.decodeToString(throwOnInvalidSequence = true)
        require(strict.parseToJsonElement(text).hasTypesOf(serializer.descriptor)) { "A value is of the wrong type" }
        return strict.decodeFromString(serializer, text)
    }

    /** Reads only what tells whether the rest can be read, so it ignores every other field. */
    fun probe(bytes: ByteArray): Probe {
        val top = strict.parseToJsonElement(bytes.decodeToString()) as? JsonObject
        val version = top?.get("schemaVersion") as? JsonPrimitive
        return Probe(
            format = top?.get("format").text(),
            schemaVersion = version?.takeIf { !it.isString }?.longOrNull,
            rootType = (top?.get("root") as? JsonObject)?.get("type").text(),
        )
    }

    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

    // The decoder reads "5" as the number 5.
    private fun JsonElement.hasTypesOf(descriptor: SerialDescriptor): Boolean =
        when (this) {
            JsonNull -> {
                true
            }

            is JsonPrimitive -> {
                isString == (descriptor.kind == PrimitiveKind.STRING)
            }

            is JsonArray -> {
                descriptor.kind != StructureKind.LIST || all { it.hasTypesOf(descriptor.getElementDescriptor(0)) }
            }

            is JsonObject -> {
                descriptor.kind != StructureKind.CLASS ||
                    all { (name, value) ->
                        val index = descriptor.getElementIndex(name)
                        index == CompositeDecoder.UNKNOWN_NAME ||
                            value.hasTypesOf(descriptor.getElementDescriptor(index))
                    }
            }
        }
}
