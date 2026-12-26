package dk.rohden.denz.domain.exercise

/**
 * Stored references as they are shown: those to missing or deleted items are left out, repeats are shown once and the
 * gaps are closed. Nothing is written.
 */
fun <T : Any> resolveReferences(
    ids: List<String?>,
    live: Map<String, T>,
): List<T> = ids.filterNotNull().distinct().mapNotNull(live::get)

/** A name from another device can be longer than the limit, and is then cut for display. */
fun String.cutForDisplay(maxCodePoints: Int): String =
    if (codePointCount(0, length) <= maxCodePoints) {
        this
    } else {
        substring(0, offsetByCodePoints(0, maxCodePoints)) + "…"
    }
