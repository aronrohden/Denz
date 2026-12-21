package dk.rohden.denz.data.user

const val DISPLAY_NAME_MAX_CODE_POINTS = 40

enum class DisplayNameRejection {
    TOO_LONG,
    LINE_BREAK,
    CONTROL_CHARACTER,
}

sealed interface DisplayNameResult {
    data class Accepted(
        val displayName: String?,
    ) : DisplayNameResult

    data class Rejected(
        val rejection: DisplayNameRejection,
    ) : DisplayNameResult
}

fun validateDisplayName(input: String): DisplayNameResult {
    val trimmed = input.trim()
    val rejection =
        input.rejectedCharacter()
            ?: DisplayNameRejection.TOO_LONG.takeIf { displayNameLength(trimmed) > DISPLAY_NAME_MAX_CODE_POINTS }
    return if (rejection != null) {
        DisplayNameResult.Rejected(rejection)
    } else {
        DisplayNameResult.Accepted(trimmed.ifEmpty { null })
    }
}

fun displayNameLength(input: String): Int {
    val trimmed = input.trim()
    return trimmed.codePointCount(0, trimmed.length)
}

private fun String.rejectedCharacter(): DisplayNameRejection? =
    codePoints()
        .toArray()
        .asSequence()
        .firstNotNullOfOrNull { codePoint ->
            when (Character.getType(codePoint).toByte()) {
                Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> {
                    DisplayNameRejection.LINE_BREAK
                }

                Character.CONTROL -> {
                    if (codePoint in LINE_BREAK_CONTROLS) {
                        DisplayNameRejection.LINE_BREAK
                    } else {
                        DisplayNameRejection.CONTROL_CHARACTER
                    }
                }

                else -> {
                    null
                }
            }
        }

private val LINE_BREAK_CONTROLS = setOf(0x0A, 0x0B, 0x0C, 0x0D, 0x85)
