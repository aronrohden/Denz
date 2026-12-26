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
    val duplicates = others.filter { it.name.trim().folded() == name.folded() }
    val error =
        when {
            name.isEmpty() -> NameError.EMPTY
            name.codePointCount(0, name.length) > NAME_MAX_CODE_POINTS -> NameError.TOO_LONG
            duplicates.any { !it.archived } -> NameError.DUPLICATE
            duplicates.isNotEmpty() -> NameError.DUPLICATE_ARCHIVED
            else -> null
        }
    return if (error == null) NameResult.Valid(name) else NameResult.Invalid(error)
}

private fun String.folded(): String = lowercase(Locale.ROOT)

// Control characters, line and paragraph separators, and halves of a surrogate pair.
private fun String.hasInvalidCharacter(): Boolean =
    codePoints().anyMatch { codePoint ->
        when (Character.getType(codePoint).toByte()) {
            Character.CONTROL, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.SURROGATE -> true
            else -> false
        }
    }
