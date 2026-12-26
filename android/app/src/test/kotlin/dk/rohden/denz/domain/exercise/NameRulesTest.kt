package dk.rohden.denz.domain.exercise

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.Test

class NameRulesTest {
    private val existing =
        listOf(
            ExistingName("Biceps", archived = false),
            ExistingName("Neck", archived = true),
        )

    private fun error(input: String) = (validateName(input, existing) as? NameResult.Invalid)?.error

    @Test
    fun aNameIsTrimmed() {
        assertThat(validateName("  Serratus  ", existing)).isEqualTo(NameResult.Valid("Serratus"))
    }

    @Test
    fun onlySpacesIsEmpty() {
        assertThat(error("")).isEqualTo(NameError.EMPTY)
        assertThat(error("    ")).isEqualTo(NameError.EMPTY)
    }

    @Test
    fun fortyCharactersFitAndFortyOneDoNot() {
        assertThat(validateName("a".repeat(40), existing)).isEqualTo(NameResult.Valid("a".repeat(40)))
        assertThat(error("a".repeat(41))).isEqualTo(NameError.TOO_LONG)
    }

    @Test
    fun anEmojiCountsAsOneCharacter() {
        val name = "\uD83D\uDCAA".repeat(40)

        assertThat(validateName(name, existing)).isEqualTo(NameResult.Valid(name))
        assertThat(error(name + "\uD83D\uDCAA")).isEqualTo(NameError.TOO_LONG)
    }

    @Test
    fun lineBreaksAndOtherControlCharactersAreInvalid() {
        listOf("a\nb", "a\rb", "a\tb", "a\u0000b", "a\u0085b", "a\u2028b", "a\u2029b", "Neck\n", "a\uD800").forEach {
            assertThat(error(it), name = it).isEqualTo(NameError.INVALID_CHARACTERS)
        }
    }

    @Test
    fun aNameIsUniqueIgnoringCaseAndOuterSpaces() {
        assertThat(error("biceps ")).isEqualTo(NameError.DUPLICATE)
        assertThat(error("BICEPS")).isEqualTo(NameError.DUPLICATE)
    }

    @Test
    fun aNameOfAnArchivedItemIsReportedAsSuch() {
        assertThat(error("neck")).isEqualTo(NameError.DUPLICATE_ARCHIVED)
    }

    @Test
    fun caseIsFoldedWithoutTheRulesOfTheRegion() {
        val others = listOf(ExistingName("iliacus", archived = false))

        assertThat(validateName("ILIACUS", others)).isEqualTo(NameResult.Invalid(NameError.DUPLICATE))
    }

    @Test
    fun aMovementIsTrimmedAndHoldsOneToSixtyCharacters() {
        assertThat(validateMovement("  Chest Press ")).isEqualTo(NameResult.Valid("Chest Press"))
        assertThat(validateMovement("    ")).isEqualTo(NameResult.Invalid(NameError.EMPTY))
        assertThat(validateMovement("a".repeat(60))).isEqualTo(NameResult.Valid("a".repeat(60)))
        assertThat(validateMovement("a".repeat(61))).isEqualTo(NameResult.Invalid(NameError.TOO_LONG))
        val emoji = "\uD83D\uDCAA".repeat(60)
        assertThat(validateMovement(emoji)).isEqualTo(NameResult.Valid(emoji))
        assertThat(validateMovement("Chest\nPress")).isEqualTo(NameResult.Invalid(NameError.INVALID_CHARACTERS))
    }

    @Test
    fun alternateNamesAreSplitTrimmedAndKeptOnce() {
        assertThat(parseAlternateNames("Bench Press, , Flat Press, bench press"))
            .isEqualTo(AlternateNamesResult.Valid(listOf("Bench Press", "Flat Press")))
        assertThat(parseAlternateNames(" , ")).isEqualTo(AlternateNamesResult.Valid(emptyList()))
    }

    @Test
    fun alternateNamesHaveLimits() {
        fun error(input: String) = (parseAlternateNames(input) as? AlternateNamesResult.Invalid)?.error

        assertThat(error("a,b,c,d,e")).isEqualTo(null)
        assertThat(error("a,b,c,d,e,f")).isEqualTo(AlternateNamesError.TOO_MANY)
        assertThat(error("a".repeat(60))).isEqualTo(null)
        assertThat(error("a".repeat(61))).isEqualTo(AlternateNamesError.NAME_TOO_LONG)
        // Four names of 48 characters and their three separators are 198 characters, and 200 with 2 more.
        val four = listOf('a', 'b', 'c', 'd').map { it.toString().repeat(48) }
        assertThat(error((four.dropLast(1) + "d".repeat(50)).joinToString(","))).isEqualTo(null)
        assertThat(error((four.dropLast(1) + "d".repeat(51)).joinToString(",")))
            .isEqualTo(AlternateNamesError.TOTAL_TOO_LONG)
        assertThat(error("a\nb")).isEqualTo(AlternateNamesError.INVALID_CHARACTERS)
    }
}
