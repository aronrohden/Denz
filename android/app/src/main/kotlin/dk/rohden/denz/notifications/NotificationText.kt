package dk.rohden.denz.notifications

private const val NAME_LENGTH = 60

// Characters that break a line, hide text or turn its direction.
private val unshown =
    setOf(
        Character.CONTROL,
        Character.FORMAT,
        Character.LINE_SEPARATOR,
        Character.PARAGRAPH_SEPARATOR,
    ).mapTo(mutableSetOf()) { it.toInt() }

/** A name as it may go into a notification: synced names are not trusted. */
internal fun notificationName(name: String): String {
    val shown = StringBuilder()
    name.codePoints().filter { Character.getType(it) !in unshown }.forEach { shown.appendCodePoint(it) }
    // Not in the middle of a character that takes two.
    val splits = shown.length > NAME_LENGTH && shown[NAME_LENGTH - 1].isHighSurrogate()
    return shown.take(if (splits) NAME_LENGTH - 1 else NAME_LENGTH).toString()
}
