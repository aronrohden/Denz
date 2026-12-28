package dk.rohden.denz.domain.portable

private val refPattern = Regex("""[A-Za-z0-9_-]{1,16}""")

/** The rules for the values and references of a shared file. */
object PortableValidator {
    /** Null when the file keeps every rule. */
    fun validate(file: PortableFileV3): InvalidCategory? =
        sequence {
            envelope(file)
            limits(file)
            references(file)
            file.muscleGroups.forEach { muscleGroup(it) }
            file.equipment.forEach { equipment(it) }
            file.variations.forEach { variation(it) }
            file.exercises.forEach { exercise(it, file) }
            file.exerciseBlocks.forEach { block(it, file) }
            plan(file)
            val equipmentRefs = file.equipment.mapTo(mutableSetOf()) { it.ref }
            file.gyms.forEach { gym(it, equipmentRefs) }
        }.firstOrNull()
}

private suspend fun Checks.envelope(file: PortableFileV3) {
    check(InvalidCategory.CODE, file.format == SHARE_FORMAT || file.format == DEFAULTS_FORMAT)
    check(InvalidCategory.CODE, file.schemaVersion == SCHEMA_VERSION)
    if (file.format == DEFAULTS_FORMAT) {
        check(InvalidCategory.STRUCTURE, file.root == null)
        check(InvalidCategory.RANGE, file.defaultsVersion?.let { it >= 1 } == true)
        // The author of the default programs.
        check(InvalidCategory.TEXT, file.credit?.let { isValidAuthorName(it.authorName) } != false)
    } else {
        sharedRoot(file)
    }
}

private suspend fun Checks.sharedRoot(file: PortableFileV3) {
    val root = file.root
    val type = root?.let { UnitType.fromCode(it.type) }
    check(InvalidCategory.CODE, root == null || type != null)
    // Only a program carries credit. On any other unit it is ignored.
    if (type == UnitType.PROGRAM) {
        check(InvalidCategory.TEXT, file.credit?.let { isValidAuthorName(it.authorName) } != false)
    }
    val rootRefs =
        when (type) {
            UnitType.EXERCISE -> file.exercises.map { it.ref }
            UnitType.EXERCISE_BLOCK -> file.exerciseBlocks.map { it.ref }
            UnitType.GYM -> file.gyms.map { it.ref }
            UnitType.SESSION -> file.sessions.map { it.ref }
            UnitType.ROUTINE -> file.routines.map { it.ref }
            UnitType.PROGRAM -> file.programs.map { it.ref }
            null -> emptyList()
        }
    check(InvalidCategory.REFERENCE, root?.ref in rootRefs)
}

private fun isValidAuthorName(name: String): Boolean {
    val trimmed = name.trim()
    return trimmed.codePointCount(0, trimmed.length) in 1..Limits.AUTHOR_NAME_CODE_POINTS &&
        name.hasNoRefusedCharacter()
}

private suspend fun Checks.limits(file: PortableFileV3) {
    val sections =
        listOf(
            file.muscleGroups.size to Limits.MUSCLE_GROUPS,
            file.equipment.size to Limits.EQUIPMENT,
            file.variations.size to Limits.VARIATIONS,
            file.exercises.size to Limits.EXERCISES,
            file.exerciseBlocks.size to Limits.ITEMS,
            file.gyms.size to Limits.GYMS,
            file.programs.size to Limits.ITEMS,
            file.routines.size to Limits.ITEMS,
            file.sessions.size to Limits.ITEMS,
        )
    check(InvalidCategory.LIMIT, sections.all { (size, limit) -> size <= limit })
    check(InvalidCategory.LIMIT, sections.sumOf { it.first } <= Limits.ITEMS)
}

private suspend fun Checks.references(file: PortableFileV3) {
    val refs =
        file.muscleGroups.map { it.ref } +
            file.equipment.map { it.ref } +
            file.variations.map { it.ref } +
            file.exercises.map { it.ref } +
            file.exerciseBlocks.map { it.ref } +
            file.gyms.map { it.ref } +
            file.programs.map { it.ref } +
            file.routines.map { it.ref } +
            file.sessions.map { it.ref }
    check(InvalidCategory.REFERENCE, refs.all(refPattern::matches) && refs.size == refs.toSet().size)
}
