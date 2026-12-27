package dk.rohden.denz.domain.portable

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** A file that has passed every check, with nothing in it that its root does not use. */
data class ValidatedContent(
    val file: PortableFileV2,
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
    readers: Map<Int, (ByteArray) -> PortableFileV2> = formatReaders,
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
    reader: (ByteArray) -> PortableFileV2,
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
private fun PortableFileV2.withoutUnused(): PortableFileV2 {
    val root = root ?: return this
    val blocks = exerciseBlocks.filter { it.ref == root.ref }
    val usedExercises =
        exercises.filter { exercise -> exercise.ref == root.ref || blocks.any { it.exercise == exercise.ref } }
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
    )
}
