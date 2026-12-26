package dk.rohden.denz.domain.exercise

import java.text.Normalizer
import java.util.Locale

/** Code points of the search text. */
const val SEARCH_MAX_CODE_POINTS = 100

private val combiningMarks = Regex("""\p{Mn}+""")
private val apostrophes = Regex("""['‘’ʼ`´]""")
internal val hyphens = Regex("""\p{Pd}""")
internal val wordBreaks = Regex("""[\s\p{Pd}]+""")

fun capSearchText(text: String): String =
    if (text.codePointCount(0, text.length) <= SEARCH_MAX_CODE_POINTS) {
        text
    } else {
        text.substring(0, text.offsetByCodePoints(0, SEARCH_MAX_CODE_POINTS))
    }

// Case, accents and apostrophes make no difference.
internal fun String.folded(): String =
    Normalizer
        .normalize(this, Normalizer.Form.NFD)
        .replace(combiningMarks, "")
        .lowercase(Locale.ROOT)
        .replace(apostrophes, "")

/** The words of the search text, each of which has to be found. */
fun searchWords(query: String): List<String> =
    capSearchText(query).folded().split(wordBreaks).filter { it.isNotEmpty() }

/** A text prepared for searching, with its hyphens both as spaces and left out. */
class SearchKey(
    text: String,
) {
    private val spaced = text.folded().replace(hyphens, " ")
    private val closed = text.folded().replace(hyphens, "")

    operator fun contains(word: String): Boolean = word in spaced || word in closed
}

/** A word was found in each. [alternateNames] are those that are needed to explain the match. */
data class SearchMatch(
    val alternateNames: List<String>,
)

class ExerciseSearch(
    nameParts: List<String>,
    alternateNames: List<String>,
) {
    private val name = SearchKey(nameParts.joinToString(" "))
    private val alternates = alternateNames.map { it to SearchKey(it) }

    /** Null when a word is found neither in the name parts nor in an alternate name. */
    fun match(words: List<String>): SearchMatch? {
        var needed: MutableSet<String>? = null
        for (word in words) {
            if (word in name) continue
            val found = alternates.filter { word in it.second }
            if (found.isEmpty()) return null
            val names = needed ?: mutableSetOf<String>().also { needed = it }
            if (found.none { it.first in names }) names += found.first().first
        }
        return SearchMatch(needed?.toList().orEmpty())
    }
}
