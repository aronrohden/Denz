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
    input.rejectedCharacter()?.let { return DisplayNameResult.Rejected(it) }

    val start = input.indexOfFirst { !it.isWhitespace() }
    val end = input.indexOfLast { !it.isWhitespace() } + 1
    // A code point takes at most two UTF-16 units. Don't count or copy an oversized name.
    return when {
        start == -1 -> {
            DisplayNameResult.Accepted(null)
        }

        end - start > 2 * DISPLAY_NAME_MAX_CODE_POINTS ||
            input.codePointCount(start, end) > DISPLAY_NAME_MAX_CODE_POINTS -> {
            DisplayNameResult.Rejected(DisplayNameRejection.TOO_LONG)
        }

        else -> {
            DisplayNameResult.Accepted(input.substring(start, end))
        }
    }
}

fun displayNameLength(input: String): Int {
    val trimmed = input.trim()
    return trimmed.codePointCount(0, trimmed.length)
}

private fun String.rejectedCharacter(): DisplayNameRejection? {
    var index = 0
    while (index < length) {
        val codePoint = codePointAt(index)
        val rejection =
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
        if (rejection != null) return rejection
        index += Character.charCount(codePoint)
    }
    return null
}

private val LINE_BREAK_CONTROLS = setOf(0x0A, 0x0B, 0x0C, 0x0D, 0x85)
