package dk.rohden.denz.domain.portable

/**
 * How the file of each version is read as one of the current version. A new version adds its reader here and makes the
 * readers of the older versions migrate what they decode one version further.
 */
val formatReaders: Map<Int, (ByteArray) -> PortableFileV2> =
    mapOf(
        1 to { PortableJson.decode(it, PortableFileV1.serializer()).toV2() },
        SCHEMA_VERSION to { PortableJson.decode(it) },
    )

// Version 1 had no gyms, so everything it holds stays as it is.
internal fun PortableFileV1.toV2() =
    PortableFileV2(
        format = format,
        schemaVersion = 2,
        root = root,
        credit = credit,
        defaultsVersion = defaultsVersion,
        muscleGroups = muscleGroups,
        equipment = equipment,
        variations = variations,
        exercises = exercises,
        exerciseBlocks = exerciseBlocks,
    )
