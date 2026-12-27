package dk.rohden.denz.domain.exercise

import java.util.Locale

/** Code points of a muscle group, equipment or variation name. */
const val NAME_MAX_CODE_POINTS = 40

/** Code points of a movement and of each alternate name. */
const val MOVEMENT_MAX_CODE_POINTS = 60

enum class NameError {
    EMPTY,
    TOO_LONG,
    INVALID_CHARACTERS,
    DUPLICATE,
    DUPLICATE_ARCHIVED,
}

sealed interface NameResult {
    data class Valid(
        val name: String,
    ) : NameResult

    data class Invalid(
        val error: NameError,
    ) : NameResult
}

/** The name of another item of the same kind that is not deleted. */
data class ExistingName(
    val name: String,
    val archived: Boolean,
)

fun validateName(
    input: String,
    others: List<ExistingName>,
): NameResult {
    if (input.hasInvalidCharacter()) return NameResult.Invalid(NameError.INVALID_CHARACTERS)

    val name = input.trim()
    val duplicates = others.filter { it.name.trim().ignoringCase() == name.ignoringCase() }
    val error =
        when {
            name.isEmpty() -> NameError.EMPTY
            name.codePointLength() > NAME_MAX_CODE_POINTS -> NameError.TOO_LONG
            duplicates.any { !it.archived } -> NameError.DUPLICATE
            duplicates.isNotEmpty() -> NameError.DUPLICATE_ARCHIVED
            else -> null
        }
    return if (error == null) NameResult.Valid(name) else NameResult.Invalid(error)
}

/** The trimmed movement, or why it cannot be stored. Two exercises may share a movement. */
fun validateMovement(input: String): NameResult {
    if (input.hasInvalidCharacter()) return NameResult.Invalid(NameError.INVALID_CHARACTERS)

    val movement = input.trim()
    return when {
        movement.isEmpty() -> NameResult.Invalid(NameError.EMPTY)
        movement.codePointLength() > MOVEMENT_MAX_CODE_POINTS -> NameResult.Invalid(NameError.TOO_LONG)
        else -> NameResult.Valid(movement)
    }
}

const val ALTERNATE_NAMES_MAX_COUNT = 5

/** Code points of all alternate names together, as they are stored. */
const val ALTERNATE_NAMES_MAX_CODE_POINTS = 200

const val ALTERNATE_NAMES_SEPARATOR = ", "

enum class AlternateNamesError {
    TOO_MANY,
    NAME_TOO_LONG,
    TOTAL_TOO_LONG,
    INVALID_CHARACTERS,
}

sealed interface AlternateNamesResult {
    data class Valid(
        val names: List<String>,
    ) : AlternateNamesResult

    data class Invalid(
        val error: AlternateNamesError,
    ) : AlternateNamesResult
}

/** Names separated by commas. Empty and repeated ones are dropped. */
fun parseAlternateNames(input: String): AlternateNamesResult {
    if (input.hasInvalidCharacter()) return AlternateNamesResult.Invalid(AlternateNamesError.INVALID_CHARACTERS)

    val names =
        input
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.ignoringCase() }
    val error =
        when {
            names.size > ALTERNATE_NAMES_MAX_COUNT -> {
                AlternateNamesError.TOO_MANY
            }

            names.any { it.codePointLength() > MOVEMENT_MAX_CODE_POINTS } -> {
                AlternateNamesError.NAME_TOO_LONG
            }

            names.joinToString(ALTERNATE_NAMES_SEPARATOR).codePointLength() > ALTERNATE_NAMES_MAX_CODE_POINTS -> {
                AlternateNamesError.TOTAL_TOO_LONG
            }

            else -> {
                null
            }
        }
    return if (error == null) AlternateNamesResult.Valid(names) else AlternateNamesResult.Invalid(error)
}

private fun String.codePointLength(): Int = codePointCount(0, length)

internal fun String.ignoringCase(): String = lowercase(Locale.ROOT)

// Control characters, line and paragraph separators, and halves of a surrogate pair.
private fun String.hasInvalidCharacter(): Boolean = codePoints().anyMatch(::isInvalidNameCodePoint)

internal fun isInvalidNameCodePoint(codePoint: Int): Boolean =
    when (Character.getType(codePoint).toByte()) {
        Character.CONTROL, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.SURROGATE -> true
        else -> false
    }
