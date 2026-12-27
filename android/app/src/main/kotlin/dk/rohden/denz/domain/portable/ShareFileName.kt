package dk.rohden.denz.domain.portable

private const val MAX_CODE_POINTS = 60
private val reserved = "/\\:*?\"<>|".map { it.code }.toSet()
private const val FALLBACK = "Denz exercise"
private const val EXTENSION = ".denz.json"

/** A file name that every file system takes, which is [fallback] where nothing of [name] is left. */
fun shareFileName(
    name: String,
    fallback: String = FALLBACK,
): String {
    val safe =
        buildString {
            name.codePoints().forEach {
                if (it in reserved || isRefusedInName(it)) append('_') else appendCodePoint(it)
            }
        }
    val base = safe.trimDotsAndSpaces().takeCodePoints(MAX_CODE_POINTS).trimDotsAndSpaces()
    return base.ifEmpty { fallback } + EXTENSION
}

private fun String.trimDotsAndSpaces() = trim { it == '.' || it.isWhitespace() }
