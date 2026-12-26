package dk.rohden.denz.domain.portable

private val literals = setOf("true", "false", "null")
private val number = Regex("""-?(0|[1-9]\d*)(\.\d+)?([eE][+-]?\d+)?""")
private val specialNumber = Regex("""[+-]?(NaN|Infinity)""")
private const val AFTER_LITERAL = " \t\r\n,:]}"
private const val HEX_DIGITS = "0123456789abcdefABCDEF"
private const val UNICODE_ESCAPE_LENGTH = 4

/**
 * One pass over a file before it is decoded. It accepts only plain JSON within the limits on depth and token length, so
 * that the work and the stack of the decoder are bounded, and refuses a repeated key, which a decoder would resolve
 * silently.
 */
object PreScanner {
    /** Null when the file may be decoded. */
    fun scan(bytes: ByteArray): PortableError? =
        try {
            Scan(bytes.decodeToString(throwOnInvalidSequence = true)).document()
            null
        } catch (_: CharacterCodingException) {
            PortableError.Damaged
        } catch (refused: Refused) {
            refused.error
        }
}

private class Refused(
    val error: PortableError,
) : Exception()

private fun damaged(): Nothing = throw Refused(PortableError.Damaged)

private fun invalid(): Nothing = throw Refused(PortableError.Invalid(InvalidCategory.STRUCTURE))

private class Scan(
    private val text: String,
) {
    private var at = 0

    fun document() {
        value(depth = 0)
        skipWhitespace()
        if (at < text.length) damaged()
    }

    private fun value(depth: Int) {
        skipWhitespace()
        when (peek()) {
            '{' -> objectValue(depth + 1)
            '[' -> container(depth + 1, ']') { value(depth + 1) }
            '"' -> string()
            else -> literal()
        }
    }

    private fun objectValue(depth: Int) {
        val keys = mutableSetOf<String>()
        container(depth, '}') {
            skipWhitespace()
            if (peek() != '"') damaged()
            if (!keys.add(string())) invalid()
            skipWhitespace()
            if (!take(':')) damaged()
            value(depth)
        }
    }

    private fun container(
        depth: Int,
        end: Char,
        item: () -> Unit,
    ) {
        if (depth > Limits.DEPTH) invalid()
        at++
        skipWhitespace()
        if (take(end)) return
        do {
            item()
            skipWhitespace()
        } while (take(','))
        if (!take(end)) damaged()
    }

    private fun string(): String {
        at++
        val start = at
        val decoded = StringBuilder()
        while (true) {
            val char = peek().also { at++ }
            if (char == '"') return decoded.toString()
            if (at - start > Limits.TOKEN_CHARS) invalid()
            if (char < ' ') damaged()
            decoded.append(if (char == '\\') escape() else char)
        }
    }

    private fun escape(): Char =
        when (val char = peek().also { at++ }) {
            '"', '\\', '/' -> char
            'b' -> '\b'
            'f' -> '\u000c'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> unicodeEscape()
            else -> damaged()
        }

    private fun unicodeEscape(): Char {
        val digits = text.substring(at, minOf(at + UNICODE_ESCAPE_LENGTH, text.length))
        if (digits.length < UNICODE_ESCAPE_LENGTH || digits.any { it !in HEX_DIGITS }) damaged()
        at += UNICODE_ESCAPE_LENGTH
        return digits.toInt(HEX_DIGITS_RADIX).toChar()
    }

    private fun literal() {
        val start = at
        while (at < text.length && text[at] !in AFTER_LITERAL) at++
        val token = text.substring(start, at)
        if (token.length > Limits.TOKEN_CHARS || specialNumber.matches(token)) invalid()
        if (token !in literals && !number.matches(token)) damaged()
    }

    private fun skipWhitespace() {
        while (at < text.length && text[at] in " \t\r\n") at++
    }

    private fun peek(): Char = if (at < text.length) text[at] else damaged()

    private fun take(char: Char): Boolean = (at < text.length && text[at] == char).also { if (it) at++ }

    private companion object {
        const val HEX_DIGITS_RADIX = 16
    }
}
