package dk.rohden.denz.domain.portable

import dk.rohden.denz.domain.exercise.isInvalidNameCodePoint

private val bidiControls = setOf(0x202A..0x202E, 0x2066..0x2069)

/** What no name in a file may contain: what the app refuses to store, and controls that reorder text. */
internal fun isRefusedInName(codePoint: Int): Boolean =
    isInvalidNameCodePoint(codePoint) || bidiControls.any { codePoint in it }

internal fun String.takeCodePoints(count: Int): String =
    if (codePointCount(0, length) <= count) this else substring(0, offsetByCodePoints(0, count))

/** The text without refused characters, trimmed and cut to [maxCodePoints] without a mark. */
internal fun cleanedName(
    text: String,
    maxCodePoints: Int,
): String =
    buildString { text.codePoints().forEach { if (!isRefusedInName(it)) appendCodePoint(it) } }
        .trim()
        .takeCodePoints(maxCodePoints)
        .trim()

private const val SLUG = """\.[a-z0-9_]{1,40}"""

/** The form of `muscle.front_delts`, or for an option `option.<exercise>.<equipment>.<convention>`. */
internal enum class DefaultKeyPrefix(
    val pattern: Regex,
) {
    MUSCLE(Regex("muscle$SLUG")),
    EQUIPMENT(Regex("equipment$SLUG")),
    VARIATION(Regex("variation$SLUG")),
    EXERCISE(Regex("exercise$SLUG")),
    OPTION(Regex("option$SLUG$SLUG$SLUG")),
    GYM(Regex("gym$SLUG")),
    PROGRAM(Regex("program$SLUG")),
}

internal fun isValidDefaultKey(
    key: String,
    prefix: DefaultKeyPrefix,
): Boolean = key.length <= Limits.DEFAULT_KEY_LENGTH && prefix.pattern.matches(key)
