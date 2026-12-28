package dk.rohden.denz.domain.program

import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.exercise.isInvalidNameCodePoint

/** Code points of a program name. */
const val PROGRAM_NAME_MAX_CODE_POINTS = 60

/** Code points of a phase or session name. */
const val PLAN_NAME_MAX_CODE_POINTS = 40

const val NOTES_MAX_CODE_POINTS = 1_000

/** The trimmed name of a program, which has one. */
fun validateProgramName(input: String): NameResult {
    val result = validateText(input, PROGRAM_NAME_MAX_CODE_POINTS)
    return if (result is NameResult.Valid && result.name.isEmpty()) NameResult.Invalid(NameError.EMPTY) else result
}

/** The trimmed name of a phase or session. An empty one shows its number. */
fun validatePlanName(input: String): NameResult = validateText(input, PLAN_NAME_MAX_CODE_POINTS)

/** Notes are kept as typed and may have line breaks. */
fun validateNotes(input: String): NameResult {
    val invalid = input.codePoints().anyMatch { !it.isLineBreak() && isInvalidNameCodePoint(it) }
    return when {
        invalid -> NameResult.Invalid(NameError.INVALID_CHARACTERS)
        input.codePointCount(0, input.length) > NOTES_MAX_CODE_POINTS -> NameResult.Invalid(NameError.TOO_LONG)
        else -> NameResult.Valid(input)
    }
}

private fun validateText(
    input: String,
    maxCodePoints: Int,
): NameResult {
    if (input.codePoints().anyMatch(::isInvalidNameCodePoint)) {
        return NameResult.Invalid(NameError.INVALID_CHARACTERS)
    }
    val text = input.trim()
    return if (text.codePointCount(0, text.length) > maxCodePoints) {
        NameResult.Invalid(NameError.TOO_LONG)
    } else {
        NameResult.Valid(text)
    }
}

private fun Int.isLineBreak(): Boolean = this == '\n'.code || this == '\r'.code
