package dk.rohden.denz.domain.portable

/** Why a file is refused, without anything from the file. */
enum class InvalidCategory {
    LIMIT,
    REFERENCE,
    CODE,
    RANGE,
    TEXT,
}

private val refPattern = Regex("""[A-Za-z0-9_-]{1,16}""")

/** The rules for the values and references of a shared file. */
object PortableValidator {
    /** Null when the file keeps every rule. */
    fun validate(file: PortableFileV1): InvalidCategory? =
        sequence {
            envelope(file)
            limits(file)
            references(file)
            file.muscleGroups.forEach { muscleGroup(it) }
            file.equipment.forEach { equipment(it) }
            file.variations.forEach { variation(it) }
            file.exercises.forEach { exercise(it, file) }
            file.exerciseBlocks.forEach { block(it, file) }
        }.firstOrNull()
}

private suspend fun Checks.envelope(file: PortableFileV1) {
    check(InvalidCategory.CODE, file.format == SHARE_FORMAT && file.schemaVersion == SCHEMA_VERSION)
    val rootRefs =
        when (file.root?.let { UnitType.fromCode(it.type) }) {
            UnitType.EXERCISE -> file.exercises.map { it.ref }
            UnitType.EXERCISE_BLOCK -> file.exerciseBlocks.map { it.ref }
            else -> emptyList()
        }
    check(InvalidCategory.REFERENCE, file.root?.ref in rootRefs)
}

private suspend fun Checks.limits(file: PortableFileV1) {
    val sections =
        listOf(
            file.muscleGroups.size to Limits.MUSCLE_GROUPS,
            file.equipment.size to Limits.EQUIPMENT,
            file.variations.size to Limits.VARIATIONS,
            file.exercises.size to Limits.EXERCISES,
            file.exerciseBlocks.size to Limits.ITEMS,
        )
    check(InvalidCategory.LIMIT, sections.all { (size, limit) -> size <= limit })
    check(InvalidCategory.LIMIT, sections.sumOf { it.first } <= Limits.ITEMS)
}

private suspend fun Checks.references(file: PortableFileV1) {
    val refs =
        file.muscleGroups.map { it.ref } +
            file.equipment.map { it.ref } +
            file.variations.map { it.ref } +
            file.exercises.map { it.ref } +
            file.exerciseBlocks.map { it.ref }
    check(InvalidCategory.REFERENCE, refs.all(refPattern::matches) && refs.size == refs.toSet().size)
}
