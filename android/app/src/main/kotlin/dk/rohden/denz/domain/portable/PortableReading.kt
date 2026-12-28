package dk.rohden.denz.domain.portable

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** A file that has passed every check, with nothing in it that its root does not use. */
data class ValidatedContent(
    val file: PortableFileV3,
)

sealed interface ReadResult {
    data class Accepted(
        val content: ValidatedContent,
    ) : ReadResult

    data class Refused(
        val error: PortableError,
    ) : ReadResult
}

/** Every check of a file's bytes. [importable] holds the unit types that a shared file may have as its root. */
suspend fun readPortableFile(
    bytes: ByteArray,
    importable: Set<UnitType>,
    format: String = SHARE_FORMAT,
    readers: Map<Int, (ByteArray) -> PortableFileV3> = formatReaders,
): ReadResult {
    val unscannable = if (bytes.size > Limits.FILE_BYTES) PortableError.TooLarge else PreScanner.scan(bytes)
    if (unscannable != null) return ReadResult.Refused(unscannable)
    currentCoroutineContext().ensureActive()
    val probe = PortableJson.probe(bytes)
    return versionGate(probe, format, readers.keys, importable)?.let(ReadResult::Refused)
        ?: decodeAndValidate(bytes, readers.getValue(checkNotNull(probe.schemaVersion).toInt()))
}

private suspend fun decodeAndValidate(
    bytes: ByteArray,
    reader: (ByteArray) -> PortableFileV3,
): ReadResult {
    currentCoroutineContext().ensureActive()
    val file =
        try {
            reader(bytes)
        } catch (_: IllegalArgumentException) {
            return ReadResult.Refused(PortableError.Invalid(InvalidCategory.STRUCTURE))
        }
    currentCoroutineContext().ensureActive()
    return when (val broken = PortableValidator.validate(file)) {
        null -> ReadResult.Accepted(ValidatedContent(file.withoutUnused()))
        InvalidCategory.LIMIT -> ReadResult.Refused(PortableError.TooLarge)
        else -> ReadResult.Refused(PortableError.Invalid(broken))
    }
}

// What the root does not use is neither counted nor saved. Every item of the default content counts as used.
private fun PortableFileV3.withoutUnused(): PortableFileV3 {
    val root = root ?: return this
    val rootPrograms = programs.filter { it.ref == root.ref }
    val phaseRefs = rootPrograms.flatMapTo(mutableSetOf(root.ref)) { it.phases }
    val usedRoutines = routines.filter { it.ref in phaseRefs }
    val sessionRefs =
        usedRoutines.flatMapTo(mutableSetOf(root.ref)) { routine -> routine.days.flatMap { it.sessions } }
    val usedSessions = sessions.filter { it.ref in sessionRefs }
    val blockRefs = usedSessions.flatMapTo(mutableSetOf(root.ref)) { it.blocks }
    val blocks = exerciseBlocks.filter { it.ref in blockRefs }
    val exerciseRefs = blocks.mapTo(mutableSetOf(root.ref)) { it.exercise }
    val usedExercises = exercises.filter { it.ref in exerciseRefs }
    val rootGyms = gyms.filter { it.ref == root.ref }
    val used =
        usedExercises
            .flatMap { exercise -> exercise.muscles + exercise.variations + exercise.options.map { it.equipment } }
            .toSet() + rootGyms.flatMap { gym -> gym.equipment.map { it.equipment } }
    return copy(
        credit = credit.takeIf { root.type == UnitType.PROGRAM.code },
        muscleGroups = muscleGroups.filter { it.ref in used },
        equipment = equipment.filter { it.ref in used },
        variations = variations.filter { it.ref in used },
        exercises = usedExercises,
        exerciseBlocks = blocks,
        gyms = rootGyms,
        programs = rootPrograms,
        routines = usedRoutines,
        sessions = usedSessions,
    )
}
