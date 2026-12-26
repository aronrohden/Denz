package dk.rohden.denz.domain.portable

/**
 * How the file of each version is read as one of the current version. A new version adds its reader here and makes the
 * readers of the older versions migrate what they decode one version further.
 */
val formatReaders: Map<Int, (ByteArray) -> PortableFileV1> = mapOf(SCHEMA_VERSION to { PortableJson.decode(it) })
