package dk.rohden.denz.domain.portable

/**
 * How the file of each version is read as one of the current version. A new version adds its reader here and makes the
 * readers of the older versions migrate what they decode one version further.
 */
val formatReaders: Map<Int, (ByteArray) -> PortableFileV3> =
    mapOf(
        1 to { PortableJson.decode(it, PortableFileV1.serializer()).toV2().toV3() },
        2 to { PortableJson.decode(it, PortableFileV2.serializer()).toV3() },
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

// Version 2 had no plans, so everything it holds stays as it is.
internal fun PortableFileV2.toV3() =
    PortableFileV3(
        format = format,
        schemaVersion = 3,
        root = root,
        credit = credit,
        defaultsVersion = defaultsVersion,
        muscleGroups = muscleGroups,
        equipment = equipment,
        variations = variations,
        exercises = exercises,
        exerciseBlocks = exerciseBlocks,
        gyms = gyms,
    )
